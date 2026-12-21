import com.nullxoid.android.edge.vault.PlanTime;
import java.time.LocalDate;
import java.util.List;
public final class PlanTimeChecks {
    public static void main(String[] args) {
        int tested = 0, validCount = 0;
        for (int start=-2; start<=1440; ++start) {
            for (int end=-2; end<=1440; ++end) {
                PlanTime t = new PlanTime(start, end);
                boolean expected = start>=-1 && start<1440 && end>=-1 && end<1440
                    && (start<0 || end<0 || start<end);
                if (t.valid()!=expected) throw new AssertionError(t);
                boolean activity = start>=-1 && start<1440 && end>=-1 && end<1440
                    && (start<0 || end<0 || start!=end);
                if (t.validActivity()!=activity) throw new AssertionError(t);
                ++tested;
                if (expected) ++validCount;
            }
        }
        assert validCount==1+1440*2+1440*1439/2;
        assert PlanTime.minute(" ")==-1;
        assert PlanTime.minute("9:30")==570;
        for (int i=-1; i<1440; ++i) assert PlanTime.minute(PlanTime.clock(i))==i;
        for (String text:List.of("-1:23","-1","2:3","24:00","12:60","3","0:00x","001:17"))
            assert PlanTime.minute(text)==null;
        var date = LocalDate.of(2028,2,29);
        var dayOnly = new PlanTime(-1, -1);
        assert !dayOnly.pastDue(date, date.atTime(23,59,59));
        assert dayOnly.pastDue(date, date.plusDays(1).atStartOfDay());
        assert dayOnly.taskLabel().equals("Due by end of day");
        assert dayOnly.activityLabel(date).equals("No set time");
        var midnight = new PlanTime(-1,0);
        assert !midnight.pastDue(date,date.atStartOfDay());
        assert !midnight.pastDue(date,date.minusDays(1).atTime(23,59));
        assert midnight.pastDue(date,date.atTime(0,1));
        assert midnight.activityLabel(date).equals("Ends 00:00");
        assert midnight.taskLabel().equals("Due 00:00");
        var t = new PlanTime(-1, 1020);
        assert t.taskLabel().equals("Due 17:00");
        assert !t.pastDue(date,date.atTime(17,0));
        assert t.pastDue(date,date.atTime(17,1));
        assert new PlanTime(550,-1).activityLabel(date).equals("Starts 09:10");
        assert new PlanTime(550,600).activityLabel(date).equals("09:10 – 10:00 · 50 min");
        assert new PlanTime(540,600).activityLabel(date).equals("09:00 – 10:00 · 1 hr");
        assert new PlanTime(540,675).activityLabel(date).equals("09:00 – 11:15 · 2 hr 15 min");
        assert new PlanTime(540,600).taskLabel().equals("Starts 09:00 · Due 10:00");
        assert PlanTime.loggedMinutes("")==0;
        assert PlanTime.loggedMinutes("45")==45;
        assert PlanTime.loggedMinutes(" 1440 ")==1440;
        assert PlanTime.loggedMinutes("0001")==1;
        for(String text:List.of("-1","1441","99999999999","1.2","2:45","abc","0","NaN"))
            assert PlanTime.loggedMinutes(text)==-1;
        assert PlanTime.duration(875).equals("14 hr 35 min");
        assert PlanTime.duration(1440).equals("24 hr");
        assert PlanTime.duration(27000000).equals("450000 hr");
        var eastern = java.time.ZoneId.of("America/New_York");
        var overnight = new PlanTime(1200,480);
        assert overnight.elapsed(LocalDate.of(2026,12,21), eastern)==720;
        assert overnight.elapsed(LocalDate.of(2024,3,9),eastern)==660;
        assert overnight.elapsed(LocalDate.of(2024,11,2),eastern)==780;
        assert new PlanTime(150,210).elapsed(LocalDate.of(2024,3,10),eastern)==0;
        assert new PlanTime(90,210).elapsed(LocalDate.of(2024,11,3),eastern)==0;
        System.out.println("PASS ordinary, spring, fall overnight lengths and DST boundary ambiguity");
        System.out.printf("PASS %,d possible time pairs (incl. out of bounds), %,d valid task ranges. All clock minutes, due dates, labels and durations passed.%n", tested, validCount);
    }
}
