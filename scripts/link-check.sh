P=app.agenda.calendar.dev; O=$RUNNER_TEMP/out; mkdir -p $O
adb install -r app/build/outputs/apk/dev/*.apk
for p in READ_CALENDAR WRITE_CALENDAR POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$p; done
adb shell am start -W -n $P/app.agenda.calendar.MainActivity; sleep 8
adb shell "content insert --uri 'content://com.android.calendar/calendars?caller_is_syncadapter=true&account_name=x&account_type=LOCAL' --bind account_name:s:x --bind account_type:s:LOCAL --bind ownerAccount:s:x --bind name:s:Test --bind calendar_displayName:s:Test --bind calendar_color:i:-12627531 --bind calendar_access_level:i:700 --bind visible:i:1 --bind sync_events:i:1"
CAL=$(adb shell content query --uri content://com.android.calendar/calendars --projection _id | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
adb shell "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$CAL --bind title:s:Dentist --bind dtstart:l:1799676000000 --bind dtend:l:1799679600000 --bind eventTimezone:s:UTC"
EV=$(adb shell content query --uri content://com.android.calendar/events --projection _id | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
echo "calendar $CAL event $EV"
dump() { sleep 4; for i in 1 2 3; do adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml > u.xml; [ -s u.xml ] && break; sleep 2; done
python3 - <<'PY'
import xml.etree.ElementTree as E
for n in E.parse('u.xml').iter('node'):
    if n.get('text') and not n.get('text').isdigit() and len(n.get('text'))>1: print('   ',repr(n.get('text')),'enabled='+n.get('enabled'),'checked='+n.get('checked'),'selected='+n.get('selected'),n.get('package'),n.get('bounds'))
PY
}
open() { echo "=== $1"; adb shell input keyevent HOME; sleep 2; adb shell "am start -f 0x10000000 -a android.intent.action.VIEW -d content://com.android.calendar/events/$EV --el beginTime 1799676000000 --el endTime 1799679600000"; dump; }
tap() { read X Y < <(python3 - "$1" <<'PY'
import re,sys,xml.etree.ElementTree as E
for n in E.parse('u.xml').iter('node'):
    if n.get('text')==sys.argv[1]:
        a=list(map(int,re.findall(r'\d+',n.get('bounds')))); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
PY
); echo "--- tap $1 at $X $Y"; adb shell input tap $X $Y; dump; adb shell dumpsys activity activities | grep -m1 -E 'topResumedActivity'; }
adb shell "cmd package query-activities -a android.intent.action.VIEW -t vnd.android.cursor.item/event -d content://com.android.calendar/events/$EV" | grep -E 'match=|packageName=|  name=' 
open "1 fresh"; tap "Calendar Dev"
grep -q 'Just once' u.xml && tap "Just once"
open "2 after using ours"
grep -q '"Calendar"' u.xml && tap "Calendar"
grep -q 'Just once' u.xml && tap "Just once"
open "3 after using stock"; tap "Calendar Dev"
open "4 after using ours again"
tap "Always"
open "5 after Always"
adb shell dumpsys activity activities | grep -m1 topResumedActivity; adb shell dumpsys package preferred | grep -iB2 -A6 cursor.item/event | head -40
echo "--- crashes"; adb logcat -d -b crash | head -20
