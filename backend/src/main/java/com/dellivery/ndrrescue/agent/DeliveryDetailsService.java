package com.dellivery.ndrrescue.agent;

import org.springframework.stereotype.Service;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class DeliveryDetailsService {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    public LocalDate extractDate(String message) {
        return extractDate(message, DeliveryCalendar.today());
    }

    public LocalDate extractDate(String message, LocalDate today) {
        if (message == null) return null;
        String text = message.toLowerCase(Locale.ROOT);
        Set<LocalDate> dates = new LinkedHashSet<>();
        var matcher = Pattern.compile("(?<![0-9])\\d{4}-\\d{2}-\\d{2}(?![0-9])").matcher(text);
        while (matcher.find()) {
            try { dates.add(LocalDate.parse(matcher.group())); }
            catch (DateTimeException ex) { return null; }
        }

        // Match the longer relative-day phrases first so "day after tomorrow"
        // never also becomes tomorrow. Interpret kal/parson as future only in
        // this delivery-planning context; explicit past references are rejected.
        if (contains(text, "day before yesterday", "yesterday", "बीता कल", "पिछले कल", "நேற்று")) {
            return null;
        }
        if (contains(text, "day after tomorrow", "परसों", "परसो", "நாளை மறுநாள்")
                || word(text, "parso", "parson", "parsu")) {
            dates.add(today.plusDays(2));
            text = text.replace("day after tomorrow", " ")
                    .replace("परसों", " ").replace("परसो", " ")
                    .replace("நாளை மறுநாள்", " ");
            text = text.replaceAll("(?iu)\\b(?:parso|parson|parsu)\\b", " ");
        }
        if (word(text, "tomorrow", "kal") || contains(text, "कल", "நாளை")) {
            dates.add(today.plusDays(1));
        }
        if (word(text, "today", "aaj") || contains(text, "आज", "இன்று")) {
            dates.add(today);
        }
        String[][] weekdays = {
            {"monday", "somvar", "somvaar", "सोमवार", "திங்கள்"},
            {"tuesday", "mangalvar", "mangalvaar", "मंगलवार", "செவ்வாய்"},
            {"wednesday", "budhvar", "budhvaar", "बुधवार", "புதன்"},
            {"thursday", "guruvar", "guruvaar", "गुरुवार", "வியாழன்"},
            {"friday", "shukravar", "shukravaar", "शुक्रवार", "வெள்ளி"},
            {"saturday", "shanivar", "shanivaar", "शनिवार", "சனி"},
            {"sunday", "ravivar", "ravivaar", "रविवार", "ஞாயிறு"}
        };
        for (int i = 0; i < weekdays.length; i++) {
            if (word(text, weekdays[i][0], weekdays[i][1], weekdays[i][2])
                    || contains(text, weekdays[i][3], weekdays[i][4])) {
                dates.add(today.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(i + 1))));
            }
        }
        return dates.size() == 1 ? dates.iterator().next() : null;
    }

    public String extractSlot(String message) {
        if (message == null) return null;
        String text = message.toLowerCase(Locale.ROOT);
        boolean morning = word(text, "morning", "subah", "savere", "savera")
                || contains(text, "सुबह", "सवेरे", "காலை");
        boolean afternoon = word(text, "afternoon", "noon", "dopahar", "dopehar", "duphar")
                || contains(text, "दोपहर", "மதியம்");
        boolean evening = word(text, "evening", "shaam", "sham", "saam")
                || contains(text, "शाम", "மாலை");
        int matches = (morning ? 1 : 0) + (afternoon ? 1 : 0) + (evening ? 1 : 0);
        if (matches != 1) return null;
        if (morning) return "morning";
        if (afternoon) return "afternoon";
        return "evening";
    }

    public boolean mentionsDate(String message) {
        if (message == null) return false;
        String text = message.toLowerCase(Locale.ROOT);
        return Pattern.compile("\\d{4}-\\d{2}-\\d{2}").matcher(text).find()
                || word(text, "today", "tomorrow", "yesterday", "aaj", "kal", "parso", "parson",
                        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
                        "somvar", "mangalvar", "budhvar", "guruvar", "shukravar", "shanivar", "ravivar")
                || contains(text, "परसों", "परसो", "कल", "आज", "सोमवार", "मंगलवार", "बुधवार",
                        "गुरुवार", "शुक्रवार", "शनिवार", "रविवार", "நாளை", "இன்று", "நேற்று",
                        "திங்கள்", "செவ்வாய்", "புதன்", "வியாழன்", "வெள்ளி", "சனி", "ஞாயிறு");
    }

    public boolean mentionsSlot(String message) {
        if (message == null) return false;
        String text = message.toLowerCase(Locale.ROOT);
        return word(text, "morning", "afternoon", "noon", "evening", "subah", "dopahar", "shaam",
                "savere", "sham", "dopehar", "duphar")
                || contains(text, "सुबह", "दोपहर", "शाम", "காலை", "மதியம்", "மாலை");
    }

    public boolean isValidDate(LocalDate date) {
        return isValidDate(date, DeliveryCalendar.today());
    }

    public boolean isValidDate(LocalDate date, LocalDate today) {
        return date != null && !date.isBefore(today)
                && !date.isAfter(today.plusDays(3)) && date.getDayOfWeek() != DayOfWeek.SUNDAY;
    }

    private static boolean contains(String text, String... values) {
        for (String value : values) if (text.contains(value)) return true;
        return false;
    }

    private static boolean word(String text, String... values) {
        for (String value : values) {
            if (Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(value)
                    + "(?![\\p{L}\\p{N}])").matcher(text).find()) return true;
        }
        return false;
    }
}