"""Disposable host model of the proposed Move flow, never a client for Edge."""
from dataclasses import dataclass
from datetime import date, datetime, time, timedelta, timezone
from zoneinfo import ZoneInfo

EPOCH = date(1970, 1, 1)
DAY = 1440
MIN_DAY, MAX_DAY = [(d - EPOCH).days for d in (date(1900, 1, 1), date(2100, 12, 31))]


class StopMove(Exception):
    """Return to review without writing anything."""


def require(condition, reason):
    if not condition:
        raise StopMove(reason)


def instant(day, minute, zone):
    local = datetime.combine(EPOCH + timedelta(days=day), time.min) + timedelta(minutes=minute)
    options = set()
    for fold in (0, 1):
        utc = local.replace(tzinfo=zone, fold=fold).astimezone(timezone.utc)
        if utc.astimezone(zone).replace(tzinfo=None) == local:
            options.add(utc)
    require(len(options) == 1, "clock change")
    return options.pop()


def validate(day, start, end, zone):
    require(MIN_DAY <= day <= MAX_DAY and -1 <= start < DAY and -1 <= end < DAY, "range")
    require(start < 0 or start != end, "equal times")
    end_day = day + int(0 <= end < start)
    require(end_day <= MAX_DAY, "range")
    if start >= 0:
        a = instant(day, start, zone)
    if end >= 0:
        b = instant(end_day, end, zone)
    if min(start, end) >= 0:
        require(b - a == timedelta(minutes=(end - start) % DAY), "clock change")


def busy_rows(db, plan, day):
    sql = """SELECT id,revision,day,starts,ends FROM plans
             WHERE day BETWEEN ? AND ? AND done=0 AND task=0
             AND starts>=0 AND ends>=0 AND id<>?"""
    spans = []
    for ident, rev, other, a, b in db.execute(sql, (day-1, day+1, plan)):
        left = (other-day)*DAY + a
        spans.append((left, left + (b-a) % DAY, ident, rev))
    return sorted(spans)


def clashes(spans, start, end):
    blockers, minutes, covered = [], 0, start
    for left, right, ident, rev in spans:
        if left < end and start < right:
            blockers.append((left, right, ident, rev))
            minutes += max(0, min(end, right) - max(covered, left))
            covered = max(covered, right)
    return tuple(blockers), minutes


@dataclass(frozen=True)
class Move:
    plan: str
    revision: int
    task: int
    before: tuple
    after: tuple
    blockers: tuple
    overlap: int


def preview(db, plan, revision, day, new_start=None, zone_name="America/New_York"):
    zone = ZoneInfo(zone_name)
    row = db.execute("""SELECT task,day,starts,ends FROM plans
                       WHERE id=? AND revision=? AND done=0""", (plan, revision)).fetchone()
    require(row and 0 < revision < 2147483647, "stale item")
    task, old, start, end = row
    require(not db.execute("SELECT 1 FROM session_timer WHERE source=? OR task=?", (plan, plan)).fetchone(), "timer")
    require(not db.execute("SELECT 1 FROM session_details WHERE activity=? AND routine IS NOT NULL",
                           (plan,)).fetchone(), "routine")
    require(not db.execute("SELECT 1 FROM habit_taps WHERE activity=?", (plan,)).fetchone(), "linked tap")
    require(db.execute("SELECT count(*) FROM plans WHERE day=? AND id<>?", (day, plan)).fetchone()[0] < 100, "day full")
    before = (old, start, end)
    timed = not task and min(start, end) >= 0
    if timed:
        validate(*before, zone)
    if new_start is not None:
        require(timed and 0 <= new_start < DAY, "date only")
        start, end = new_start, (new_start + (end-start) % DAY) % DAY
    after = day, start, end
    validate(*after, zone)
    require(after != before, "unchanged")
    if timed:
        blockers, overlap = clashes(busy_rows(db, plan, day), start, start + (end-start) % DAY)
    else:
        blockers, overlap = (), 0
    return Move(plan, revision, task, before, after, blockers, overlap)


def later(db, move, zone_name="America/New_York"):
    if move.overlap == 0:
        return None
    day, start, end = move.after
    duration = (end-start) % DAY
    spans = busy_rows(db, move.plan, day)
    for candidate in range(start+15, DAY-duration+1, 15):
        dest = day, candidate, (candidate+duration) % DAY
        if dest == move.before or clashes(spans, candidate, candidate+duration)[0]:
            continue
        try:
            validate(*dest, ZoneInfo(zone_name))
        except StopMove:
            continue
        return candidate
    return None


class Session:
    """The test injects a final visibility/epoch/clock predicate at the commit boundary."""
    def __init__(self, db, plan, revision, zone="America/New_York"):
        self.db, self.plan, self.revision = db, plan, revision
        self.zone, self.pending, self.closed = zone, None, False

    def edit(self):
        self.pending = None

    def review(self, day, start=None):
        self.edit()
        require(not self.closed, "closed")
        self.pending = preview(self.db, self.plan, self.revision, day, start, self.zone)
        return self.pending

    def save(self, handle, accepted=False, still_active=lambda: True):
        require(not self.closed and handle is not None and handle is self.pending, "invalid ticket")
        require(not handle.overlap or accepted, "confirm overlap")
        self.closed, self.pending = True, None
        self.db.execute("BEGIN IMMEDIATE")
        try:
            day, start, end = handle.after
            changed_start = start if start != handle.before[1] else None
            live = preview(self.db, self.plan, self.revision, day, changed_start, self.zone)
            require(live == handle, "review changed")
            change = self.db.execute("""UPDATE plans SET day=?,starts=?,ends=?,revision=revision+1
                                     WHERE id=? AND revision=? AND task=? AND done=0""",
                                     (day, start, end, self.plan, self.revision, handle.task))
            require(change.rowcount == 1, "stale item")
            require(still_active(), "expired")
            self.db.commit()
        except BaseException:
            self.db.rollback()
            raise
