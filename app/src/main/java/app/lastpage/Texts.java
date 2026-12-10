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
        {"btn.close", "Close", "إغلاق"},
        {"btn.messages", "See messages (3 min)", "عرض الرسائل (3 دقائق)"},
        {"btn.plus", "+5 more minutes", "+5 دقائق إضافية"},
        {"btn.open", "Open Last Page", "فتح Last Page"},
        {"toast.tiktok", "Tap Inbox. Messages are open for 3 minutes.", "اضغط على صندوق الوارد. الرسائل متاحة لمدة 3 دقائق."},
        {"notif.title", "Last Page is counting", "Last Page يحسب وقتك"},
    };

    static String get(Store store, String key, Object... args) {
        boolean ar = "ar".equals(store.lang());
        for (String[] row : T) if (row[0].equals(key)) return String.format(Locale.US, ar ? row[2] : row[1], args);
        return key;
    }
}
