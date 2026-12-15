package app.lastpage;

import java.util.Locale;

/** The few strings the phone itself shows outside the app screens, in English and Arabic. */
final class Texts {
    private static final String[][] T = {
        {"cover.done.title", "That is your last page.", "هذه آخر صفحة لك."},
        {"cover.done.body", "Your scrolling time is used up. It resets at midnight.", "انتهى وقتك في التصفح. يبدأ من جديد عند منتصف الليل."},
        {"cover.set.title", "Set %d of %d is used up.", "انتهت المجموعة %d من %d."},
        {"cover.set.body", "Open Last Page to start set %d.", "افتح Last Page لتبدأ المجموعة %d."},
        {"cover.first.title", "Your first %s session today is over.", "انتهت أول جلسة لك اليوم في %s."},
        {"cover.first.body", "Close it now. Your normal daily limit still applies after this.", "أغلقه الآن. يبقى حدك اليومي المعتاد ساريًا بعد ذلك."},
        {"cover.stat", "Today  %s of %s", "اليوم  %s من %s"},
        {"cover.first.stat", "First session limit  %s", "حد الجلسة الأولى  %s"},
        {"cover.quest.h", "CURRENT QUEST", "المهمة الحالية"},
        {"cover.quest.also", "Also today", "أيضًا اليوم"},
        {"cover.quest.more", "+%d more", "+%d أخرى"},
        {"cover.quest.none", "No quests for today. Plan tomorrow tonight in Quests.", "لا مهام لليوم. خطّط ليوم غد في المهام."},
        {"u.h", "h", "س"}, {"u.m", "m", "د"}, {"u.s", "s", "ث"},
        {"cover.cap.title", "Your time so far is used up.", "انتهى الوقت المتاح حتى الآن."},
        {"cover.cap.body", "Open Last Page to continue set %d.", "افتح Last Page لمتابعة المجموعة %d."},
        {"btn.plus.wait", "+5 more minutes (wait %ds)", "+5 دقائق إضافية (انتظر %d ث)"},
        {"notif.quest", "Quest time", "حان وقت المهمة"},
        {"cover.bed.title", "It is bedtime.", "حان وقت النوم."},
        {"cover.bed.body", "Your apps are locked until %s.", "تطبيقاتك مقفلة حتى %s."},
        {"cover.break.title", "You are on a break.", "أنت في استراحة."},
        {"cover.break.body", "Your apps are locked until %s.", "تطبيقاتك مقفلة حتى %s."},
        {"cover.note.h", "NOTE TO SELF", "ملاحظة لنفسك"},
        {"btn.quest.done", "Mark finished", "تحديد كمنجزة"},
        {"breath.in", "Breathe in...", "شهيق..."},
        {"breath.out", "Breathe out...", "زفير..."},
        {"why.title", "Why are you opening %s?", "لماذا تفتح %s؟"},
        {"why.bored", "Bored", "ملل"},
        {"why.stressed", "Stressed", "توتر"},
        {"why.notification", "Notification", "إشعار"},
        {"why.habit", "Habit", "عادة"},
        {"why.skip", "Skip", "تخطّي"},
        {"widget.left", "%s left", "متبقي %s"},
        {"widget.setup", "Open Last Page to set a limit", "افتح Last Page لضبط الحد"},
        {"widget.lock", "Locked", "مقفل"},
        {"widget.noquest", "No quests for today", "لا مهام لليوم"},
        {"btn.messages.left", "See messages (3 min, %d left today)", "عرض الرسائل (3 دقائق، متبقي %d اليوم)"},
        {"msg.none", "No message passes left today.", "لا توجد تصاريح رسائل متبقية اليوم."},
        {"btn.close", "Close", "إغلاق"},
        {"btn.messages", "See messages (3 min)", "عرض الرسائل (3 دقائق)"},
        {"btn.plus", "+5 more minutes", "+5 دقائق إضافية"},
        {"btn.open", "Open Last Page", "فتح Last Page"},
        {"toast.tiktok", "Tap Inbox. Messages are open for 3 minutes.", "اضغط على صندوق الوارد. الرسائل متاحة لمدة 3 دقائق."},
        {"notif.title", "Last Page is counting", "Last Page يحسب وقتك"},
    };

    /** 2h 30m, without zero parts. */
    static String dur(Store store, long ms) {
        long s = Math.max(0, ms / 1000), h = s / 3600, m = s % 3600 / 60, x = s % 60;
        StringBuilder b = new StringBuilder();
        if (h > 0) b.append(h).append(get(store, "u.h")).append(' ');
        if (m > 0) b.append(m).append(get(store, "u.m")).append(' ');
        if (x > 0 || b.length() == 0) b.append(x).append(get(store, "u.s"));
        return b.toString().trim();
    }

    static String get(Store store, String key, Object... args) {
        boolean ar = "ar".equals(store.lang());
        for (String[] row : T) if (row[0].equals(key)) return String.format(Locale.US, ar ? row[2] : row[1], args);
        return key;
    }
}
