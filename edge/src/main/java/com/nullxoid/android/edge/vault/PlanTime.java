package com.nullxoid.android.edge.vault;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;

/** Floating local minutes within the selected day. Either boundary may be absent. */
public record PlanTime(int start, int end) {
    public static final int UNSET = -1;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final Pattern INPUT = Pattern.compile("[0-9]{1,2}:[0-9]{2}");

    public static String clock(int minute) {
        return minute == UNSET ? "" : LocalTime.of(minute / 60, minute % 60).format(CLOCK);
    }

    /** Blank is intentional. Null means the user typed an invalid time. */
    public static Integer minute(String text) {
        String time = text.trim();
        if (time.isEmpty()) return UNSET;
        if (!INPUT.matcher(time).matches()) return null;
        int colon = time.indexOf(':');
        int h = Integer.parseInt(time.substring(0, colon));
        int m = Integer.parseInt(time.substring(colon + 1));
        return h < 24 && m < 60 ? h * 60 + m : null;
    }

    public boolean valid() {
        return start >= UNSET && start < 1440 && end >= UNSET && end < 1440
            && (start == UNSET || end == UNSET || start < end);
    }

    public boolean validActivity() {
        return start >= UNSET && start < 1440 && end >= UNSET && end < 1440
            && (start == UNSET || end == UNSET || start != end);
    }

    public boolean overnight() { return start >= 0 && end >= 0 && end < start; }

    public int elapsed(LocalDate day, ZoneId zone) {
        if (!validActivity() || start < 0 || end < 0) return 0;
        var from = day.atStartOfDay().plusMinutes(start);
        var to = day.plusDays(overnight() ? 1 : 0).atStartOfDay().plusMinutes(end);
        if (zone.getRules().getValidOffsets(from).size() != 1 || zone.getRules().getValidOffsets(to).size() != 1) return 0;
        long elapsed = Duration.between(from.atZone(zone),to.atZone(zone)).toMinutes();
        return elapsed > 0 && elapsed <= 1440 ? (int)elapsed : 0;
    }

    /** A date-only task stays open through the entire due date, including its final minute. */
    public boolean pastDue(LocalDate day, LocalDateTime now) {
        return day.isBefore(now.toLocalDate()) || (day.equals(now.toLocalDate()) && end != UNSET
            && now.toLocalTime().toSecondOfDay() / 60 > end);
    }

    public String taskLabel() {
        String due = end == UNSET ? "Due by end of day" : "Due " + clock(end);
        // Preserve the separate start recorded by older versions.
        return start == UNSET ? due : "Starts " + clock(start) + " · " + due;
    }

    public String activityLabel(LocalDate day) {
        if (start == UNSET) return end == UNSET ? "No set time" : "Ends " + clock(end);
        if (end == UNSET) return "Starts " + clock(start);
        int span = elapsed(day,ZoneId.systemDefault());
        return clock(start) + " – " + clock(end) + (overnight() ? " next day" : "")
            + (span > 0 ? " · " + duration(span) : "");
    }

    public static String duration(int minutes) {
        return minutes < 60 ? minutes + " min" : minutes / 60 + " hr"
            + (minutes % 60 == 0 ? "" : " " + minutes % 60 + " min");
    }

    /** Minutes are optional. Zero in storage represents an unknown duration, never an estimate. */
    public static int loggedMinutes(String text) {
        String value = text.trim();
        if (value.isEmpty()) return 0;
        if (!value.matches("[0-9]{1,4}")) return -1;
        int minutes = Integer.parseInt(value);
        return minutes >= 1 && minutes <= 1440 ? minutes : -1;
    }
}
