package app.lastpage;

import java.util.Locale;

/** The few strings the phone itself shows outside the app screens, in English and Arabic. */
final class Texts {
    private static final String[][] T = {
        {"cover.done.title", "Daily limit reached.", "تم بلوغ الحد اليومي."},
        {"cover.done.body", "Locked apps reopen at midnight.", "تُفتح التطبيقات المقفلة عند منتصف الليل."},
        {"cover.set.title", "Set %d of %d complete.", "اكتملت المجموعة %d من %d."},
        {"cover.set.body", "Open Last Page to start set %d.", "افتح Last Page لبدء المجموعة %d."},
        {"cover.first.title", "First %s session complete.", "انتهت أول جلسة في %s اليوم."},
        {"cover.first.body", "Close the app. Your daily limit applies from here.", "أغلق التطبيق. يسري حدك اليومي من الآن."},
        {"cover.stat", "Used today  %s of %s", "المستخدم اليوم  %s من %s"},
        {"cover.first.stat", "First session  %s", "الجلسة الأولى  %s"},
        {"cover.quest.h", "CURRENT QUEST", "المهمة الحالية"},
        {"cover.quest.also", "Also today", "أيضًا اليوم"},
        {"cover.quest.more", "+%d more", "+%d أخرى"},
        {"cover.quest.none", "No open quests for today.", "لا توجد مهام مفتوحة لليوم."},
        {"u.h", "h", "س"}, {"u.m", "m", "د"}, {"u.s", "s", "ث"},
        {"cover.cap.title", "Available time used.", "استُهلك الوقت المتاح."},
        {"cover.cap.body", "Open Last Page to continue set %d.", "افتح Last Page لمتابعة المجموعة %d."},
        {"btn.plus.wait", "Add 5 minutes (wait %ds)", "إضافة 5 دقائق (انتظر %d ث)"},
        {"notif.quest", "Quest due", "موعد المهمة"},
        {"cover.bed.title", "Bedtime lock active.", "قفل وقت النوم نشط."},
        {"cover.bed.body", "Apps are locked until %s.", "التطبيقات مقفلة حتى %s."},
        {"cover.break.title", "Break in progress.", "الاستراحة جارية."},
        {"cover.break.body", "Apps are locked until %s.", "التطبيقات مقفلة حتى %s."},
        {"cover.note.h", "PERSONAL NOTE", "ملاحظة شخصية"},
        {"btn.quest.done", "Mark as done", "تحديد كمنجزة"},
        {"breath.in", "Breathe in", "شهيق"},
        {"breath.out", "Breathe out", "زفير"},
        {"why.title", "Why are you opening %s?", "لماذا تفتح %s؟"},
        {"why.bored", "Bored", "ملل"},
        {"why.stressed", "Stressed", "توتر"},
        {"why.notification", "Notification", "إشعار"},
        {"why.habit", "Habit", "عادة"},
        {"why.skip", "Skip", "تخطّي"},
        {"widget.left", "%s left", "متبقي %s"},
        {"widget.setup", "Open Last Page to set a limit", "افتح Last Page لضبط الحد"},
        {"widget.lock", "Locked", "مقفل"},
        {"widget.noquest", "No open quests", "لا توجد مهام مفتوحة"},
        {"btn.messages.left", "See messages (3 min, %d left)", "عرض الرسائل (3 دقائق، متبقي %d)"},
        {"msg.none", "No message passes left today.", "لا توجد تصاريح رسائل متبقية اليوم."},
        {"btn.close", "Close", "إغلاق"},
        {"btn.messages", "See messages (3 min)", "عرض الرسائل (3 دقائق)"},
        {"btn.plus", "Add 5 minutes", "إضافة 5 دقائق"},
        {"btn.open", "Open Last Page", "فتح Last Page"},
        {"toast.tiktok", "Open Inbox. Messages are available for 3 minutes.", "افتح صندوق الوارد. الرسائل متاحة لمدة 3 دقائق."},
        {"intent.duration.title", "Set an intention.", "حدّد نيتك."},
        {"intent.duration.body", "How long do you intend to stay in %s?", "كم من الوقت تنوي البقاء في %s؟"},
        {"intent.duration.option", "%d minutes", "%d دقائق"},
        {"intent.complete.title", "Session complete.", "انتهت الجلسة."},
        {"intent.complete.body", "You chose a time for this visit. Pause here, then decide what comes next.", "حدّدت وقتًا لهذه الزيارة. توقّف هنا قليلًا ثم قرّر ما تريد فعله."},
        {"notif.title", "Last Page is monitoring usage", "Last Page يراقب الاستخدام"},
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
