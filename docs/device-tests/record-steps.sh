# Records each phone action with the screen and the events it produced. Run on the machine that hosts Umami and GlitchTip
# (it reads them with docker exec, read-only). Usage: PHONE_OWNER=<name> . docs/device-tests/record-steps.sh; step B1 "what I did" scripts/device/phone tap "<label>"
# Filters Umami to one phone model (SM-S928U1): change the model in umami() for another phone.
# Sourced by each step. Records every action with what the screen showed and what the receivers got.
S="${RJ_DIR:-/tmp/rj-device-run}"; mkdir -p "$S"
export PHONE_OWNER="${PHONE_OWNER:?set PHONE_OWNER to your session name}"
WT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PH="$WT/scripts/device/phone"
SER="$(head -n1 "${XDG_CONFIG_HOME:-$HOME/.config}/android-test-phone/serial")"
LOG=$S/actions.md
umami() { docker exec umami-postgres psql -U umami -d umami -At -F ' | ' -c "select to_char(e.created_at at time zone 'UTC','HH24:MI:SS'), coalesce(e.event_name,'pageview '||e.url_path) from website_event e where e.created_at >= '$1' and exists (select 1 from event_data d where d.website_event_id=e.event_id and d.data_key='model' and d.string_value='SM-S928U1') order by e.created_at"; }
glitch() { docker exec sentry-glitchtip ./manage.py shell -c "
from apps.issue_events.models import IssueEvent
import datetime
t=datetime.datetime.fromisoformat('$1'.replace(' ','T')).replace(tzinfo=datetime.timezone.utc)
for e in IssueEvent.objects.filter(issue__project_id=2, timestamp__gte=t).order_by('timestamp'): print('EV', e.timestamp.strftime('%H:%M:%S'), e.title[:60])
" 2>&1 | grep '^EV'; }
# step <id> "<what I did>" <cmd...>   runs the command, waits, records screen + events
step() { local id="$1" what="$2"; shift 2; local t0; t0=$(date -u +'%Y-%m-%d %H:%M:%S'); local out; out=$("$@" 2>&1 | tail -3); sleep "${WAIT:-4}"
  { echo "### $id  $(date -u +%H:%M:%SZ)  $what"; [ -n "$out" ] && echo "- cmd output: $(echo "$out" | tr '\n' ' ' | cut -c1-160)"; echo "- screen: $("$PH" ui 2>/dev/null | cut -f2 | head -22 | tr '\n' '|' | cut -c1-420)"; echo "- umami (test phone) since $t0: $(umami "$t0" | tr '\n' ';' | cut -c1-400)"; echo "- glitchtip p2 since $t0: $(glitch "$t0" | tr '\n' ';')"; echo; } | tee -a $LOG; }
