package com.kyubang.kakaofocus;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.LinkedHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Collections;

/** Notification metadata tracking with optional local capture of only web URLs. */
public class NotificationWatcher extends NotificationListenerService {
    private static final String KAKAO_PACKAGE = "com.kakao.talk";
    private static final String HIDDEN_TITLE = "android.hiddenConversationTitle";
    private static volatile NotificationWatcher current;
    private static volatile long lastRebindElapsed;
    private final android.os.Handler miniHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable miniRecheck = () -> {
        if (current == this) refreshMini();
    };
    private long miniEmptySince = -1L;
    private String miniObservedBinding = "";
    private static final long MINI_EMPTY_GRACE_MS = 1200L;
    private void scheduleMiniRecheck(long delay) {
        miniHandler.removeCallbacks(miniRecheck);
        miniHandler.postDelayed(miniRecheck, delay);
    }

    static boolean isConnected() {
        return current != null;
    }

    static boolean refreshConfiguredRooms() {
        NotificationWatcher listener = current;
        if (listener == null) return false;
        listener.refreshSnapshot();
        return isConnected();
    }

    static boolean reconnectIfNeeded(Context context) {
        if (refreshConfiguredRooms()) return true;
        if (!WidgetUpdater.hasAccess(context)) return false;
        long now = SystemClock.elapsedRealtime();
        if (lastRebindElapsed != 0 && now - lastRebindElapsed < 30_000L) return false;
        lastRebindElapsed = now;
        try {
            requestRebind(new ComponentName(context, NotificationWatcher.class));
        } catch (RuntimeException ignored) {}
        return false;
    }

    @Override public void onListenerConnected() {
        super.onListenerConnected();
        current = this;
        lastRebindElapsed = 0;
        RoomStore.setConnected(this, true);
        refreshSnapshot();
    }

    @Override public void onListenerDisconnected() {
        miniHandler.removeCallbacksAndMessages(null);
        miniEmptySince = -1L;
        if (current == this) current = null;
        RoomStore.setConnected(this, false);
        MiniChatStore.clear();
        MiniChatWidgetProvider.updateAll(this);
        RoomInsightsStore.clearPreviews(this);
        WidgetUpdater.updateAll(this);
        try {
            requestRebind(new ComponentName(this, NotificationWatcher.class));
        } catch (RuntimeException ignored) {}
        super.onListenerDisconnected();
    }

    @Override public void onDestroy() {
        miniHandler.removeCallbacksAndMessages(null);
        if (current == this) current = null;
        RoomStore.setConnected(this, false);
        MiniChatStore.clear();
        MiniChatWidgetProvider.updateAll(this);
        RoomInsightsStore.clearPreviews(this);
        WidgetUpdater.updateAll(this);
        super.onDestroy();
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || !KAKAO_PACKAGE.equals(sbn.getPackageName())) return;
        // Capture the posted notification itself; the active list may not yet
        // contain it, or a later Kakao update may replace it before the scan.
        try { captureMiniPosted(sbn); } catch (RuntimeException ignored) {}
        boolean tracing = RoomStore.isDiagnosticActive(this);
        if (tracing) RoomStore.traceDiagnostic(this, "① 수신", "카카오톡 알림 도착");
        try {
            rememberNotification(sbn);
            Notification n = sbn.getNotification();
            if (n != null && n.extras != null
                    && (n.flags & Notification.FLAG_ONGOING_EVENT) == 0) {
                try (LinkArchiveStore archive = new LinkArchiveStore(this)) {
                    String source = value(n.extras, Notification.EXTRA_CONVERSATION_TITLE);
                    if (source.isEmpty()) source = value(n.extras, HIDDEN_TITLE);
                    if (source.isEmpty()) source = value(n.extras, Notification.EXTRA_TITLE);
                    archive.saveNotification(n, source);
                } catch (RuntimeException ignored) {
                    // Link collection is best-effort, never interrupts notification tracking.
                }
            }
            int matched = -1;
            boolean individual = isEligible(sbn, false);
            if (individual) {
                String[] rooms = new String[RoomStore.ROOM_COUNT];
                for (int i = 0; i < rooms.length; i++) rooms[i] = RoomStore.name(this, i);
                matched = matchEntry(sbn, rooms, new int[RoomStore.ROOM_COUNT], false);
                // Keep notifications for EVERY Kakao chat in the activity report,
                // including rooms that weren't manually registered.
                String fingerprint = RoomStore.conversationToken(this,
                        "arrival|" + sbn.getKey() + "|" + n.when + "|"
                                + latestMessageSignature(n));
                if (matched >= 0) {
                    RoomInsightsStore.notePosted(this, matched, fingerprint);
                } else {
                    ShortcutInfo shortcut = conversationShortcut(sbn);
                    String raw = rawIdentity(sbn, shortcut);
                    // Fallback grouping is generic if Kakao did not supply a unique ID.
                    String token = RoomStore.conversationToken(this,
                            raw.isEmpty() ? "unidentified_other" : raw);
                    String conversation = value(n.extras, Notification.EXTRA_CONVERSATION_TITLE);
                    if (conversation.isEmpty()) conversation = value(n.extras, HIDDEN_TITLE);
                    if (conversation.isEmpty() && shortcut != null
                            && shortcut.getShortLabel() != null)
                        conversation = shortcut.getShortLabel().toString();
                    if (conversation.isEmpty()) conversation = "이름 미제공 카톡 알림";
                    OtherChatsStore.record(this, token, conversation, fingerprint);
                }
            }
            if (tracing) {
                if (n == null || n.extras == null) {
                    RoomStore.traceDiagnostic(this, "② 식별", "알림 정보 없음");
                } else {
                    ShortcutInfo shortcut = conversationShortcut(sbn);
                    String identity = rawIdentity(sbn, shortcut);
                    LinkedHashSet<String> candidates = potentialRoomNames(sbn, shortcut);
                    RoomStore.traceDiagnostic(this, "② 식별",
                            (identity.isEmpty() ? "대화별 ID 미제공" : "대화별 ID 확인됨")
                            + " / 방 이름 후보 " + candidates.size() + "개");
                    RoomStore.traceDiagnostic(this, "③ 매칭",
                            matched >= 0 ? "등록된 톡방 " + (matched + 1) + "번 일치"
                                    : "일치 없음 · 톡방 이름 또는 직접 연결 확인 필요");
                }
            }
        } catch (RuntimeException broken) {
            if (tracing) RoomStore.traceDiagnostic(this, "오류", "알림 메타데이터 처리 실패");
            // A malformed notification must not disconnect the whole listener.
        }
        refreshSnapshot();
        if (tracing) RoomStore.traceDiagnostic(this, "④ 갱신",
                isConnected() ? "위젯 갱신 요청 완료 (표시 여부 별도)"
                        : "알림 서비스 연결 확인 필요");
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null || !KAKAO_PACKAGE.equals(sbn.getPackageName())) return;
        refreshSnapshot();
        // Some devices update the active snapshot just after the callback.
        // Reconcile once more with the latest snapshot, never a cached one.
        scheduleMiniRecheck(1400L);
    }

    private void refreshSnapshot() {
        if (current != this) return;
        StatusBarNotification[] active;
        try {
            active = getActiveNotifications();
        } catch (RuntimeException failed) {
            // Temporarily inaccessible snapshot: preserve last known counts.
            RoomStore.setConnected(this, false);
            WidgetUpdater.updateAll(this);
            return;
        }
        refreshMiniChat(active);
        int[] counts = new int[RoomStore.ROOM_COUNT];
        String[] rooms = new String[RoomStore.ROOM_COUNT];
        @SuppressWarnings("unchecked")
        List<String>[] previews = new List[RoomStore.ROOM_COUNT];
        for (int i = 0; i < rooms.length; i++) {
            rooms[i] = RoomStore.name(this, i);
            previews[i] = new ArrayList<>();
        }
        if (active != null) {
            List<StatusBarNotification> individuals = new ArrayList<>();
            for (StatusBarNotification sbn : active)
                if (isEligible(sbn, false)) individuals.add(sbn);
            // Latest posts first; show a short extractive digest, not AI-generated text.
            Collections.sort(individuals,
                    (a, b) -> Long.compare(b.getPostTime(), a.getPostTime()));
            for (StatusBarNotification sbn : individuals) {
                try {
                    rememberNotification(sbn);
                    // Also scan already-visible Kakao notifications when the listener reconnects.
                    // UNIQUE URLs prevent duplicate bookmarks after each refresh.
                    try (LinkArchiveStore archive = new LinkArchiveStore(this)) {
                        Notification n = sbn.getNotification();
                        String source = value(n.extras, Notification.EXTRA_CONVERSATION_TITLE);
                        if (source.isEmpty()) source = value(n.extras, HIDDEN_TITLE);
                        if (source.isEmpty()) source = value(n.extras, Notification.EXTRA_TITLE);
                        archive.saveNotification(n, source);
                    } catch (RuntimeException ignored) {}
                    int room = matchEntry(sbn, rooms, counts, false);
                    if (room >= 0 && RoomInsightsStore.previewsEnabled(this)) {
                        List<String> lines = previewLines(sbn.getNotification());
                        for (String line : lines)
                            if (previews[room].size() < 20 && !previews[room].contains(line))
                                previews[room].add(line);
                    }
                } catch (RuntimeException ignored) {
                    // A single malformed Kakao notification must not block other rooms.
                }
            }
            for (StatusBarNotification sbn : active) {
                if (!isEligible(sbn, true)) continue;
                try {
                    Notification n = sbn.getNotification();
                    try (LinkArchiveStore archive = new LinkArchiveStore(this)) {
                        String source = value(n.extras, Notification.EXTRA_CONVERSATION_TITLE);
                        if (source.isEmpty()) source = value(n.extras, HIDDEN_TITLE);
                        if (source.isEmpty()) source = value(n.extras, Notification.EXTRA_TITLE);
                        archive.saveNotification(n, source);
                    }
                    matchEntry(sbn, rooms, counts, true);
                } catch (RuntimeException ignored) {}
            }
        }
        RoomInsightsStore.replaceActivePreviews(this, previews);
        RoomStore.saveCounts(this, counts);
        RoomStore.setConnected(this, true);
        WidgetUpdater.updateAll(this);
    }

    // Mini chat is deliberately separate from the fuzzy matching used for count widgets.
    // Never route a reply using a name alone or a group summary.
    static final class MiniTarget {
        final String token,label;
        final StatusBarNotification sbn;
        MiniTarget(String token,String label,StatusBarNotification sbn) {
            this.token=token; this.label=label; this.sbn=sbn;
        }
    }
    private MiniTarget miniTarget(StatusBarNotification sbn) {
        if(!isEligible(sbn,false)) return null;
        ShortcutInfo shortcut=conversationShortcut(sbn);
        String identity=rawIdentity(sbn,shortcut);
        if(identity.isEmpty()) return null;
        Bundle e=sbn.getNotification().extras;
        String label=value(e,Notification.EXTRA_CONVERSATION_TITLE);
        if(label.isEmpty())label=value(e,HIDDEN_TITLE);
        if(label.isEmpty()&&shortcut!=null&&shortcut.getShortLabel()!=null)
            label=shortcut.getShortLabel().toString().trim();
        if(label.isEmpty()&&!e.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION,false))
            label=value(e,Notification.EXTRA_TITLE);
        if(isGeneric(label))return null;
        String token=RoomStore.conversationToken(this,identity);
        if(token.isEmpty()) return null;
        return new MiniTarget(token,label,sbn);
    }
    private List<MiniTarget> miniTargets(StatusBarNotification[] active) {
        List<MiniTarget> result=new ArrayList<>();
        if(active!=null) for(StatusBarNotification s:active) {
            try { MiniTarget t=miniTarget(s); if(t!=null)result.add(t); }
            catch(RuntimeException ignored){}
        }
        result.sort((a,b)->Long.compare(b.sbn.getPostTime(),a.sbn.getPostTime()));
        return result;
    }
    static List<MiniTarget> miniChoices() {
        NotificationWatcher w=current;
        if(w==null)return new ArrayList<>();
        try {
            List<MiniTarget> all=w.miniTargets(w.getActiveNotifications());
            List<MiniTarget> result=new ArrayList<>();
            for(MiniTarget t:all) {
                boolean ambiguous=false,duplicate=false;
                for(MiniTarget other:all)
                    if(t.token.equals(other.token)&&!t.label.equals(other.label))ambiguous=true;
                for(MiniTarget old:result)if(t.token.equals(old.token))duplicate=true;
                if(!ambiguous&&!duplicate)result.add(t);
            }
            return result;
        }catch(RuntimeException e){return new ArrayList<>();}
    }
    private List<MiniTarget> selectedMini(StatusBarNotification[] active) {
        String token=MiniChatStore.token(this),label=MiniChatStore.label(this);
        List<MiniTarget> found=new ArrayList<>();
        if(token.isEmpty())return found;
        for(MiniTarget t:miniTargets(active)) {
            if(!token.equals(t.token))continue;
            if(!label.equals(t.label))return new ArrayList<>();
            found.add(t);
        }
        return found;
    }
    private void syncMiniBinding() {
        String binding=MiniChatStore.token(this)+"|"+MiniChatStore.label(this);
        if(!binding.equals(miniObservedBinding)) {
            miniObservedBinding=binding;
            miniEmptySince=-1L;
            miniHandler.removeCallbacks(miniRecheck);
        }
    }

    private void captureMiniPosted(StatusBarNotification sbn) {
        syncMiniBinding();
        MiniTarget t=miniTarget(sbn);
        String token=MiniChatStore.token(this),label=MiniChatStore.label(this);
        if(t==null||token.isEmpty()||!token.equals(t.token)||!label.equals(t.label))return;
        // If a simultaneous notification claims the same identity with another
        // label, do not expose that conversation or route replies to it.
        StatusBarNotification[] active=getActiveNotifications();
        if(active!=null) for(MiniTarget other:miniTargets(active))
            if(token.equals(other.token)&&!label.equals(other.label))return;
        miniEmptySince=-1L;
        captureMiniLines(t);
        updateMiniWidgetSafely();
        scheduleMiniRecheck(1400L);
    }

    private void captureMiniLines(MiniTarget t) {
        Notification n=t.sbn.getNotification();
        Parcelable[] bundles=n.extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        boolean added=false;
        if(bundles!=null) {
            try {
                for(Notification.MessagingStyle.Message m:
                    Notification.MessagingStyle.Message.getMessagesFromBundleArray(bundles)) {
                    if(m==null||m.getText()==null||m.getText().length()==0)continue;
                    // MessagingStyle uses a null sender for the device owner's
                    // outgoing message. Do not count that as an incoming message.
                    if(m.getSender()==null)continue;
                    String body=m.getText().toString();
                    long at=m.getTimestamp()>0?m.getTimestamp():t.sbn.getPostTime();
                    String id="in|"+at+"|"+m.getSender()+"|"+body;
                    MiniChatStore.add(new MiniChatStore.Line(body,id,at,false));
                    added=true;
                }
            }catch(RuntimeException ignored){}
        }
        if(!added) {
            CharSequence body=n.extras.getCharSequence(Notification.EXTRA_TEXT);
            if(body==null||body.length()==0)
                body=n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            long at=n.when>0?n.when:t.sbn.getPostTime();
            String text=body==null||body.length()==0?"새 메시지 (알림 내용 미제공)":body.toString();
            // Use the notification key as well as the timestamp to distinguish
            // separate notification records with identical text.
            String id="in|fallback|"+t.sbn.getKey()+"|"+at+"|"+text;
            MiniChatStore.add(new MiniChatStore.Line(text,id,at,false));
        }
    }

    private void updateMiniWidgetSafely() {
        try { MiniChatWidgetProvider.updateAll(this); }
        catch(RuntimeException ignored) {
            // A launcher/bitmap error must not interrupt normal room counts.
        }
    }

    private void refreshMiniChat(StatusBarNotification[] active) {
        if(active==null)return;
        syncMiniBinding();
        String token=MiniChatStore.token(this),label=MiniChatStore.label(this);
        if(token.isEmpty()) { MiniChatStore.acknowledge(); updateMiniWidgetSafely(); return; }
        List<MiniTarget> targets=miniTargets(active);
        boolean present=false,ambiguous=false;
        for(MiniTarget t:targets) {
            if(!token.equals(t.token))continue;
            if(!label.equals(t.label)){ambiguous=true;continue;}
            present=true;
        }
        if(ambiguous) {
            // An ambiguous or incomplete scan is not evidence that a room was read.
            miniEmptySince=-1L;
            updateMiniWidgetSafely();
            return;
        }
        if(present) {
            miniEmptySince=-1L;
            for(MiniTarget t:targets) {
                if(!token.equals(t.token)||!label.equals(t.label))continue;
                try {captureMiniLines(t);}catch(RuntimeException ignored){}
            }
            // A chat notification may contain only its latest message. Retain
            // previous pending messages until the entire chat notification clears.
        } else if(MiniChatStore.count()>0) {
            long now=SystemClock.elapsedRealtime();
            if(miniEmptySince<0L) {
                miniEmptySince=now;
                scheduleMiniRecheck(MINI_EMPTY_GRACE_MS+100L);
            } else if(now-miniEmptySince>=MINI_EMPTY_GRACE_MS) {
                MiniChatStore.acknowledge();
                miniEmptySince=-1L;
            } else {
                scheduleMiniRecheck(MINI_EMPTY_GRACE_MS-(now-miniEmptySince)+100L);
            }
        } else miniEmptySince=-1L;
        updateMiniWidgetSafely();
    }
    static void refreshMini() {
        NotificationWatcher w=current;
        if(w!=null)try{w.refreshMiniChat(w.getActiveNotifications());}catch(RuntimeException ignored){}
    }
    private static final class MiniReply {
        final Notification.Action action;
        final android.app.RemoteInput input;
        MiniReply(Notification.Action a,android.app.RemoteInput i){action=a;input=i;}
    }
    // Failed handles are not retried. A new active notification can supply a new action.
    private final java.util.LinkedHashSet<android.app.PendingIntent> rejectedMiniReplies =
            new java.util.LinkedHashSet<>();
    private MiniReply replyFrom(MiniTarget target) {
        Notification.Action[] actions=target.sbn.getNotification().actions;
        if(actions==null)return null;
        MiniReply result=null;
        for(Notification.Action a:actions) {
            if(a==null||a.actionIntent==null||
                    !KAKAO_PACKAGE.equals(a.actionIntent.getCreatorPackage()))continue;
            if(Build.VERSION.SDK_INT>=31&&(a.actionIntent.isImmutable()||a.isAuthenticationRequired()))continue;
            if(Build.VERSION.SDK_INT>=28&&a.getSemanticAction()!=Notification.Action.SEMANTIC_ACTION_REPLY
                &&a.getSemanticAction()!=Notification.Action.SEMANTIC_ACTION_NONE)continue;
            android.app.RemoteInput[] inputs=a.getRemoteInputs();
            if(inputs==null||inputs.length!=1||!inputs[0].getAllowFreeFormInput())continue;
            if(result!=null)return null;
            result=new MiniReply(a,inputs[0]);
        }
        return result;
    }
    private List<MiniReply> findMiniReplies() {
        // Only live, strictly bound notifications are eligible. Do not hold or reuse
        // an action after its notification disappears, and never create a Kakao intent.
        List<MiniReply> found=new ArrayList<>();
        java.util.HashSet<android.app.PendingIntent> seen=new java.util.HashSet<>();
        for(MiniTarget target:selectedMini(getActiveNotifications())) {
            MiniReply r=replyFrom(target);
            if(r!=null&&!rejectedMiniReplies.contains(r.action.actionIntent)
                &&seen.add(r.action.actionIntent))found.add(r);
        }
        return found;
    }
    static int miniReplyCount() {
        NotificationWatcher w=current;
        if(w==null)return 0;
        try{return w.findMiniReplies().size();}catch(RuntimeException ignored){return 0;}
    }
    static boolean miniCanReply() { return miniReplyCount()>0; }
    static boolean miniSend(Context context,String expectedToken,String expectedLabel,String body) {
        NotificationWatcher w=current;
        if(w==null||expectedToken.isEmpty()||body==null||body.trim().isEmpty()||body.length()>2000||
           !expectedToken.equals(MiniChatStore.token(context))||
           !expectedLabel.equals(MiniChatStore.label(context)))return false;
        android.app.KeyguardManager km=(android.app.KeyguardManager)context.getSystemService(Context.KEYGUARD_SERVICE);
        if(km==null||km.isDeviceLocked()||km.isKeyguardLocked())return false;
        try {
            List<MiniReply> candidates=w.findMiniReplies();
            for(MiniReply r:candidates) {
                // Validate again before invoking each candidate to avoid a stale snapshot.
                boolean live=false;
                for(MiniReply currentReply:w.findMiniReplies())
                    if(r.action.actionIntent.equals(currentReply.action.actionIntent)
                        &&r.input.getResultKey().equals(currentReply.input.getResultKey())){live=true;break;}
                if(!live)continue;
                Intent fill=new Intent();
                Bundle results=new Bundle();
                results.putCharSequence(r.input.getResultKey(),body);
                android.app.RemoteInput.addResultsToIntent(new android.app.RemoteInput[]{r.input},fill,results);
                if(Build.VERSION.SDK_INT>=28)android.app.RemoteInput.setResultsSource(fill,android.app.RemoteInput.SOURCE_FREE_FORM_INPUT);
                try {
                    r.action.actionIntent.send(context,0,fill);
                } catch(android.app.PendingIntent.CanceledException canceled) {
                    w.rejectedMiniReplies.add(r.action.actionIntent);
                    if(w.rejectedMiniReplies.size()>128)
                        w.rejectedMiniReplies.remove(w.rejectedMiniReplies.iterator().next());
                    // CanceledException means no dispatch occurred; another live handle may work.
                    continue;
                }
                long at=System.currentTimeMillis();
                MiniChatStore.add(new MiniChatStore.Line(body,"out|"+java.util.UUID.randomUUID(),at,true));
                return true;
            }
        }catch(RuntimeException e){return false;}
        return false;
    }

    /** Only extracts text from notifications currently present in Android's shade. */
    private static List<String> previewLines(Notification notification) {
        List<String> result = new ArrayList<>();
        if (notification == null || notification.extras == null) return result;
        Bundle extras = notification.extras;
        Parcelable[] bundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (bundles != null && bundles.length > 0) {
            try {
                List<Notification.MessagingStyle.Message> messages =
                        Notification.MessagingStyle.Message.getMessagesFromBundleArray(bundles);
                for (int i = messages.size() - 1; i >= 0 && result.size() < 20; i--) {
                    Notification.MessagingStyle.Message m = messages.get(i);
                    if (m == null || m.getText() == null) continue;
                    String text = RoomInsightsStore.cleanPreview(m.getText().toString());
                    if (text.isEmpty()) continue;
                    String sender = m.getSender() == null ? "" : m.getSender().toString();
                    sender = RoomInsightsStore.cleanPreview(sender);
                    String line = sender.isEmpty() ? text : sender + " · " + text;
                    if (!result.contains(line)) result.add(line);
                }
            } catch (RuntimeException ignored) {
                // KakaoTalk may use a different notification style.
            }
        }
        if (result.isEmpty()) {
            CharSequence content = extras.getCharSequence(Notification.EXTRA_TEXT);
            if (content == null) content = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (content != null) {
                String line = RoomInsightsStore.cleanPreview(content.toString());
                if (!line.isEmpty()) result.add(line);
            }
        }
        return result;
    }

    private static String latestMessageSignature(Notification n) {
        List<String> lines = previewLines(n);
        return lines.isEmpty() ? "" : lines.get(0);
    }

    private static boolean isEligible(StatusBarNotification sbn, boolean summary) {
        if (sbn == null || !KAKAO_PACKAGE.equals(sbn.getPackageName())) return false;
        Notification n = sbn.getNotification();
        return n != null && n.extras != null
                && (n.flags & Notification.FLAG_ONGOING_EVENT) == 0
                && ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) == summary;
    }

    private ShortcutInfo conversationShortcut(StatusBarNotification sbn) {
        if (Build.VERSION.SDK_INT < 31) return null;
        try {
            RankingMap rankingMap = getCurrentRanking();
            Ranking rank = new Ranking();
            if (rankingMap != null && rankingMap.getRanking(sbn.getKey(), rank))
                return rank.getConversationShortcutInfo();
        } catch (RuntimeException ignored) {}
        return null;
    }

    /** Select the most specific per-conversation ID. Never use a shared group key. */
    private String rawIdentity(StatusBarNotification sbn, ShortcutInfo shortcut) {
        Notification n = sbn.getNotification();
        if (n == null) return "";
        if (shortcut != null && shortcut.getId() != null
                && !shortcut.getId().isEmpty()) return "sc:" + shortcut.getId();
        String shortcutId = n.getShortcutId();
        if (shortcutId != null && !shortcutId.isEmpty()) return "sc:" + shortcutId;
        if (n.extras != null) {
            Object thread = n.extras.get("threadId");
            if (thread instanceof Number && ((Number) thread).longValue() > 0)
                return "th:" + thread.toString();
            if (thread instanceof String && !((String) thread).isEmpty())
                return "th:" + thread;
        }
        String tag = sbn.getTag();
        if (tag != null && !tag.isEmpty() && !tag.equals("chat_message"))
            return "tag:" + tag;
        return "";
    }

    private LinkedHashSet<String> potentialRoomNames(StatusBarNotification sbn,
                                                       ShortcutInfo shortcut) {
        Bundle e = sbn.getNotification().extras;
        LinkedHashSet<String> names = new LinkedHashSet<>();
        if (shortcut != null && shortcut.getShortLabel() != null)
            addRoomName(names, shortcut.getShortLabel().toString());
        addRoomName(names, value(e, Notification.EXTRA_CONVERSATION_TITLE));
        addRoomName(names, value(e, HIDDEN_TITLE));
        addRoomName(names, value(e, Notification.EXTRA_SUB_TEXT));
        addRoomName(names, value(e, Notification.EXTRA_TITLE_BIG));
        addRoomName(names, value(e, Notification.EXTRA_SUMMARY_TEXT));
        // In a group, android.title often contains only the sender's name.
        // Treat sender titles as room names only for non-group notifications.
        if (!e.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false))
            addRoomName(names, value(e, Notification.EXTRA_TITLE));
        return names;
    }

    private static void addRoomName(LinkedHashSet<String> names, String value) {
        if (!isGeneric(value)) names.add(value);
    }

    private void rememberNotification(StatusBarNotification sbn) {
        if (!isEligible(sbn, false)) return;
        Notification n = sbn.getNotification();
        ShortcutInfo shortcut = conversationShortcut(sbn);
        LinkedHashSet<String> candidates = potentialRoomNames(sbn, shortcut);
        for (String candidate : candidates) RoomStore.rememberTitle(this, candidate);

        String conversation = value(n.extras, Notification.EXTRA_CONVERSATION_TITLE);
        String hidden = value(n.extras, HIDDEN_TITLE);
        String title = value(n.extras, Notification.EXTRA_TITLE);
        String subText = value(n.extras, Notification.EXTRA_SUB_TEXT);
        boolean group = n.extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
                || !conversation.isEmpty() || !hidden.isEmpty();
        String token = RoomStore.conversationToken(this, rawIdentity(sbn, shortcut));
        String label = candidates.isEmpty() ? "" : candidates.iterator().next();
        if (!token.isEmpty())
            RoomStore.rememberConversation(this, token, label,
                    Math.max(1, sbn.getPostTime()), group);
        String note = (group ? "[단톡] " : "[알림] ")
                + "대화명:" + show(conversation.isEmpty() ? hidden : conversation)
                + " / 보조:" + show(subText)
                + " / 알림제목:" + show(title)
                + " / 대화식별자:" + (token.isEmpty() ? "미제공" : "확인됨");
        RoomStore.rememberNotificationMetadata(this, note);
    }

    private int matchEntry(StatusBarNotification sbn, String[] rooms,
                           int[] counts, boolean summaryOnly) {
        Notification n = sbn.getNotification();
        ShortcutInfo shortcut = conversationShortcut(sbn);
        LinkedHashSet<String> candidates = potentialRoomNames(sbn, shortcut);
        String token = RoomStore.conversationToken(this, rawIdentity(sbn, shortcut));
        for (int i = 0; i < RoomStore.activeRooms(this); i++) {
            if (rooms[i].isEmpty() || (summaryOnly && counts[i] > 0)) continue;
            String binding = RoomStore.boundConversation(this, i);
            boolean match = !token.isEmpty() && token.equals(binding);
            if (!match) for (String candidate : candidates) {
                if (sameRoom(rooms[i], candidate)) {
                    match = true;
                    break;
                }
            }
            if (!match) continue;
            counts[i] = Math.min(999, counts[i] + estimateCount(n.extras));
            RoomStore.noteMessageAt(this, i, sbn.getPostTime());
            return i;
        }
        return -1;
    }

    private static boolean isGeneric(String title) {
        return title == null || title.trim().isEmpty()
                || title.equalsIgnoreCase("KakaoTalk") || title.equals("카카오톡");
    }

    private static String show(String value) {
        return value.isEmpty() ? "(없음)" : value;
    }

    private static String normalize(String name) {
        return name.trim().replace('\u00a0', ' ')
                .replace("\u200b", "").replace("\ufe0f", "")
                .replaceAll("\\s+", " ");
    }

    private static boolean sameRoom(String configured, String actual) {
        if (actual == null || actual.trim().isEmpty()) return false;
        String name = normalize(configured);
        String candidate = normalize(actual);
        if (name.isEmpty()) return false;
        if (name.equals(candidate)) return true;
        if (candidate.equals("[" + name + "]")
                || candidate.equals("(" + name + ")")
                || candidate.endsWith(" (" + name + ")")
                || candidate.endsWith(" [" + name + "]")) return true;
        return candidate.matches(java.util.regex.Pattern.quote(name) + " \\(\\d{1,4}\\)");
    }

    private static String value(Bundle extras, String key) {
        CharSequence text = extras.getCharSequence(key);
        return text == null ? "" : text.toString().trim();
    }

    private static int estimateCount(Bundle extras) {
        Parcelable[] messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (messages != null && messages.length > 0) return Math.min(99, messages.length);
        CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (lines != null && lines.length > 0) return Math.min(99, lines.length);
        return 1;
    }
}
