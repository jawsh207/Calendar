#!/usr/bin/env bash
# Store screenshots of Calendar, run on an emulator by .github/workflows/screenshots.yml:
#   bash scripts/screenshots.sh path/to/app.apk
# Makes three calendars on the phone (Personal, Work, Family) and fills the weeks around today
# with made-up events, then walks through the four views, an event and the new-event screen,
# and saves each one as a PNG in $RUNNER_TEMP/shots. Steps that don't work are skipped with a
# warning.
set -u
APK=$1
OUT=${RUNNER_TEMP:-/tmp}/shots
mkdir -p "$OUT"
DUMP=/sdcard/ui.xml
N=0

# Prints the centre of an on-screen element as "x y". Ways to name it:
#   find_node TEXT                    text or description is exactly TEXT (the first one)
#   find_node containing TEXT         text contains TEXT
#   find_node last TEXT               the last element that is exactly TEXT
#   find_node below ANCHOR TEXT       the first TEXT lower on screen than ANCHOR
# A screen that is still animating can make the dump fail, so it tries three times.
find_node() {
  local try
  for try in 1 2 3; do
    if adb shell uiautomator dump "$DUMP" > /dev/null 2>&1 && adb exec-out cat "$DUMP" > "$OUT/ui.xml" 2> /dev/null; then
      python3 - "$OUT/ui.xml" "$@" <<'PY' && return 0
import re, sys, xml.etree.ElementTree as ET
args = sys.argv[2:]
mode = args[0] if args[0] in ("containing", "last", "below") and len(args) > 1 else "exact"
if mode != "exact":
    args = args[1:]
try:
    nodes = list(ET.parse(sys.argv[1]).iter("node"))
except ET.ParseError:
    sys.exit(1)
def box(n):
    m = re.findall(r"\d+", n.get("bounds", ""))
    return tuple(map(int, m)) if len(m) == 4 else None
def named(n, t):
    return t in (n.get("text"), n.get("content-desc"))
hits = []
floor = -1
if mode == "below":
    anchor = next((box(n) for n in nodes if named(n, args[0]) and box(n)), None)
    if anchor is None:
        sys.exit(1)
    floor, args = anchor[3], args[1:]
for n in nodes:
    b = box(n)
    if not b or b[1] < floor:
        continue
    if (args[0] in (n.get("text") or "")) if mode == "containing" else named(n, args[0]):
        hits.append(b)
if not hits:
    sys.exit(1)
x1, y1, x2, y2 = hits[-1] if mode == "last" else hits[0]
print((x1 + x2) // 2, (y1 + y2) // 2)
PY
    fi
    sleep 1
  done
  return 1
}

# Scrolls down until find_node's arguments are on screen (up to eight swipes).
scroll_to() {
  local i
  for i in 1 2 3 4 5 6 7 8; do
    find_node "$@" > /dev/null && return 0
    adb shell input swipe 540 1700 540 900 400
    sleep 1
  done
  echo "::warning title=Screenshots::Couldn't find \"$*\" after scrolling."
  return 1
}

# Taps what find_node finds; says so either way.
tap() {
  local at
  if at=$(find_node "$@"); then
    adb shell input tap $at
    echo "Tapped: $*"
    return 0
  fi
  echo "::warning title=Screenshots::Couldn't find \"$*\" on screen; skipped that step."
  return 1
}

# Saves the screen as the next numbered picture, named after what it shows.
shot() {
  demo_mode # again each time: once at the start doesn't always stick
  sleep 1
  N=$((N + 1))
  local file
  file=$(printf '%s/%02d-%s.png' "$OUT" "$N" "$1")
  adb exec-out screencap -p > "$file"
  echo "Saved $(basename "$file")"
}

# A tidy status bar, as in store pictures: full battery and signal, no notification icons. The
# clock is left real, so it agrees with any time the app shows.
demo_mode() {
  adb shell settings put global sysui_demo_allowed 1
  adb shell am broadcast -a com.android.systemui.demo -e command enter > /dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false > /dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 > /dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command network -e mobile show -e datatype none -e level 4 > /dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false > /dev/null
}

# Grants every runtime permission the app asks for, so no permission prompts get in the way.
grant_all() {
  for p in $(adb shell dumpsys package "$1" | sed -n '/requested permissions:/,/install permissions:/p' | grep -o 'android\.permission\.[A-Z_]*\|com\.android\.voicemail\.permission\.[A-Z_]*' | sort -u); do
    adb shell pm grant "$1" "$p" > /dev/null 2>&1 || true
  done
}

# Presses keys in order, each found by the label it shows (the last match, since a display above
# the keys can show the same text).
press() {
  local k
  for k in "$@"; do tap last "$k" > /dev/null || echo "::warning title=Screenshots::No key \"$k\"."; done
}
PKG=app.agenda.calendar

adb install "$APK" || { echo "::error::Couldn't install the APK."; exit 1; }
grant_all "$PKG"

# Times are worked out against the emulator's own clock and time zone.
NOW=$(adb shell date +%s | tr -d '\r')
TZ_OFFSET=$(adb shell date +%z | tr -d '\r')
TZ_NAME=$(adb shell getprop persist.sys.timezone | tr -d '\r'); TZ_NAME=${TZ_NAME:-UTC}
# Milliseconds for DAY days from today at HH:MM on the phone's clock.
at() {
  python3 -c "
import datetime as d
off = int('$TZ_OFFSET'[0] + '1') * (int('$TZ_OFFSET'[1:3]) * 60 + int('$TZ_OFFSET'[3:5]))
tz = d.timezone(d.timedelta(minutes=off))
today = d.datetime.fromtimestamp($NOW, tz).date()
t = d.datetime.combine(today + d.timedelta(days=$1), d.time($2, $3), tz)
print(int(t.timestamp() * 1000))"
}
# Milliseconds for the start of DAY days from today in UTC, as all-day events are stored.
day() {
  python3 -c "
import datetime as d
off = int('$TZ_OFFSET'[0] + '1') * (int('$TZ_OFFSET'[1:3]) * 60 + int('$TZ_OFFSET'[3:5]))
today = d.datetime.fromtimestamp($NOW, d.timezone(d.timedelta(minutes=off))).date()
t = d.datetime.combine(today + d.timedelta(days=$1), d.time(0, 0), d.timezone.utc)
print(int(t.timestamp() * 1000))"
}

# A calendar on this phone, made the way the app makes them (as its own sync adapter).
add_calendar() {
  adb shell "content insert --uri 'content://com.android.calendar/calendars?caller_is_syncadapter=true&account_name=On%20this%20phone&account_type=LOCAL' --bind account_name:s:'On this phone' --bind account_type:s:LOCAL --bind ownerAccount:s:'On this phone' --bind name:s:$1 --bind calendar_displayName:s:$1 --bind calendar_color:i:$2 --bind calendar_access_level:i:700 --bind visible:i:1 --bind sync_events:i:1 --bind calendar_timezone:s:$TZ_NAME"
  adb shell "content query --uri content://com.android.calendar/calendars --projection _id:name" | grep "name=$1\$" | sed 's/.*_id=\([0-9]*\).*/\1/' | head -1 | tr -d '\r'
}
PERSONAL=$(add_calendar Personal -12627531)   # indigo
WORK=$(add_calendar Work -16742021)           # teal
FAMILY=$(add_calendar Family -1666760)        # orange
echo "Calendars: Personal=$PERSONAL Work=$WORK Family=$FAMILY"

# One event: calendar, title, start ms, end ms, then optionally a place.
event() {
  adb shell "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$1 --bind title:s:'$2' --bind dtstart:l:$3 --bind dtend:l:$4 --bind eventTimezone:s:$TZ_NAME --bind eventLocation:s:'${5:-}'" \
    || echo "::warning::Couldn't add \"$2\"."
}
# An all-day event: calendar, title, first day, number of days.
allday() {
  adb shell "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$1 --bind title:s:'$2' --bind dtstart:l:$(day $3) --bind dtend:l:$(day $(( $3 + $4 ))) --bind allDay:i:1 --bind eventTimezone:s:UTC"
}
# A repeating event: calendar, title, first start ms, length (e.g. PT15M), repeat rule.
repeating() {
  adb shell "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$1 --bind title:s:'$2' --bind dtstart:l:$3 --bind duration:s:$4 --bind rrule:s:'$5' --bind eventTimezone:s:$TZ_NAME"
}

repeating "$WORK" "Team standup" "$(at -21 9 30)" PT15M "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"
repeating "$PERSONAL" "Yoga" "$(at -21 7 0)" PT1H "FREQ=WEEKLY;BYDAY=TU,TH"
event "$PERSONAL" "Lunch with Maya" "$(at 0 12 30)" "$(at 0 13 30)" "Café Rosa"
event "$WORK" "Design review" "$(at 0 15 0)" "$(at 0 16 0)" "Room 4B"
event "$PERSONAL" "Dentist" "$(at 1 10 0)" "$(at 1 11 0)" "Hart Family Dental"
event "$PERSONAL" "Gym" "$(at 1 18 0)" "$(at 1 19 0)"
event "$WORK" "Project kickoff" "$(at 2 11 0)" "$(at 2 12 0)"
event "$PERSONAL" "Dinner with Sam" "$(at 2 19 0)" "$(at 2 21 0)" "Luna Trattoria"
allday "$WORK" "Team offsite" 3 2
allday "$FAMILY" "Mom’s birthday" 5 1
event "$FAMILY" "Soccer practice" "$(at 6 10 0)" "$(at 6 11 30)" "Riverside Park"
event "$PERSONAL" "Book club" "$(at -2 19 0)" "$(at -2 20 30)"
event "$WORK" "1:1 with Grace" "$(at -1 14 0)" "$(at -1 14 30)"
event "$FAMILY" "Parent-teacher meeting" "$(at 8 16 0)" "$(at 8 16 30)" "Bright Path School"
event "$PERSONAL" "Concert" "$(at 10 20 0)" "$(at 10 22 30)" "The Blue Hall"
event "$PERSONAL" "Haircut" "$(at 12 9 0)" "$(at 12 9 45)"
event "$WORK" "Quarterly planning" "$(at 14 10 0)" "$(at 14 12 0)"
allday "$FAMILY" "Trip to the lake" 17 3
event "$WORK" "Client call" "$(at -6 13 0)" "$(at -6 14 0)"
event "$PERSONAL" "Farmers market" "$(at -4 9 0)" "$(at -4 10 30)"

adb shell am start -W -n "$PKG/.MainActivity" > /dev/null
sleep 8
tap Month && sleep 3
shot month
if tap Week; then sleep 3; shot week; fi
if tap Agenda; then sleep 3; shot agenda
  if tap "Lunch with Maya"; then sleep 3; shot event; adb shell input keyevent KEYCODE_BACK; sleep 2; fi
fi
if tap Planner; then sleep 3; shot planner; fi
# The new-event screen opens the keyboard for the title; it's put away first, since the
# emulator's keyboard isn't ours to show.
if tap "New event"; then
  sleep 3
  adb shell input keyevent KEYCODE_BACK
  sleep 2
  shot new-event
fi

adb shell cmd uimode night yes
sleep 3
adb shell am force-stop "$PKG"
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null
sleep 3
tap Month && sleep 3
shot month-dark
adb shell cmd uimode night no

ls -la "$OUT"/*.png
