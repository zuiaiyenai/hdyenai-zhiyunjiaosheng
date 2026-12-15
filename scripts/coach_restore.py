"""Deterministic synthetic history for the isolated restore drill. No model calls."""
import json
import os
import re
import sys
from types import SimpleNamespace
from uuid import NAMESPACE_URL, uuid5

from docker_fault_drill import authenticated_result, login_token, register_and_login, require_status


def key(name):
    return str(uuid5(NAMESPACE_URL, "fctts/restore-test/" + name))


SID = key("session")
EVENT = key("event")
MESSAGES = [
    dict(messageId=key(str(index)), clientMessageId=key(f"turn/{index // 2}"),
         turnNo=index // 2 + 1, role="USER" if index % 2 == 0 else "ASSISTANT",
         status="COMPLETED", content=line)
    for index, line in enumerate(("I need ticket.", "Where are you heading?",
                                  "To London today.", "There is a train at noon."))
]
REPORT = dict(scenarioCompletion="Asked for a ticket", summary="Discussed travel plans",
              strengths=["Clear destination"], nextGoals=["Use articles"],
              corrections=[dict(messageId=MESSAGES[0]["messageId"], original=MESSAGES[0]["content"],
                                revised="I need a ticket.", explanation="Use an article.", type="grammar")])


def sql(username, seed):
    if not re.fullmatch(r"phase11_[a-zA-Z0-9_]+", username):
        raise ValueError("Expected a synthetic qualification user")
    yield f"SET @owner=(SELECT user_id FROM user WHERE username='{username}');"
    if seed:
        yield f"""START TRANSACTION;
            INSERT INTO coach_session(id,user_id,scenario_code,scenario_name,status,current_turn,finished_at)
            VALUES ('{SID}',@owner,'travel','旅游咨询','FINISHED',2,NOW(6));"""
        for m in MESSAGES:
            yield f"""INSERT INTO coach_message
                (id,session_id,user_id,client_message_id,turn_no,role,content,status)
                VALUES ('{m['messageId']}','{SID}',@owner,'{m['clientMessageId']}',
                        {m['turnNo']},'{m['role']}','{m['content']}','COMPLETED');"""
        yield f"""INSERT INTO coach_report(id,session_id,user_id,status,report_json)
                VALUES ('{key("report")}','{SID}',@owner,'COMPLETED','{json.dumps(REPORT)}');
            INSERT INTO coach_outbox(event_id,aggregate_id,event_type,payload,status,published_at)
                VALUES ('{EVENT}','{SID}','REPORT_REQUESTED',
                         JSON_OBJECT('eventId','{EVENT}','sessionId','{SID}'),'SENT',NOW(6));
            COMMIT;"""
    yield f"""SELECT COUNT(*) FROM coach_session s
        JOIN coach_message m ON m.session_id=s.id AND m.user_id=s.user_id
        JOIN coach_report r ON r.session_id=s.id AND r.user_id=s.user_id
        JOIN coach_outbox o ON o.aggregate_id=s.id
        WHERE s.id='{SID}' AND s.user_id=@owner AND s.finished_at IS NOT NULL
          AND r.id='{key("report")}' AND r.report_json=CAST('{json.dumps(REPORT)}' AS JSON)
          AND o.event_id='{EVENT}' AND o.event_type='REPORT_REQUESTED' AND o.status='SENT'
          AND o.published_at IS NOT NULL AND o.payload->>'$.eventId'=o.event_id
          AND o.payload->>'$.sessionId'=s.id;
        SELECT COUNT(*) FROM information_schema.key_column_usage
        WHERE table_schema=DATABASE() AND referenced_table_schema=DATABASE()
          AND ((table_name='coach_session' AND column_name='user_id'
                AND referenced_table_name='user' AND referenced_column_name='user_id')
            OR (table_name IN ('coach_message','coach_report') AND referenced_table_name='coach_session'
                AND ((column_name='session_id' AND referenced_column_name='id')
                  OR (column_name='user_id' AND referenced_column_name='user_id')))
            OR (table_name='coach_outbox' AND column_name='aggregate_id'
                AND referenced_table_name='coach_session' AND referenced_column_name='id'));"""


def verify_api(base, username, password):
    args = SimpleNamespace(app_url=base, request_timeout=10)
    owner = login_token(base, username, password, 10)
    _, _, other = register_and_login(args)

    def get(suffix):
        path = "/coach/sessions" + suffix
        code, body = authenticated_result(args, owner, path)
        require_status("owner " + path, code, {200})
        if suffix:
            require_status("foreign " + path, authenticated_result(args, other, path)[0], {404})
        return json.loads(body)

    if SID not in [entry["sessionId"] for entry in get("")]:
        raise RuntimeError("Restored session not listed")
    detail = get("/" + SID)
    expected = dict(sessionId=SID, scenarioCode="travel", scenarioName="旅游咨询",
                    currentTurn=2, status="FINISHED", reportStatus="COMPLETED", messages=MESSAGES)
    for field, value in expected.items():
        if detail.get(field) != value:
            raise RuntimeError("Restored session mismatch: " + field)
    result = get("/" + SID + "/report")
    report = result["reportJson"]
    if isinstance(report, str):
        report = json.loads(report)
    if result["status"] != "COMPLETED" or report != REPORT:
        raise RuntimeError("Restored report does not match learner quotation")
    print("History, ordered pairs, report and cross-account rejection verified")


if __name__ == "__main__":
    user = os.environ["LOAD_TEST_USERNAME"]
    if os.environ.get("DB_NAME") != "tts_restore_verify_phase11_ci":
        raise SystemExit("Dedicated restore schema required")
    if sys.argv[1] == "api":
        verify_api("http://127.0.0.1:8081", user, os.environ["LOAD_TEST_PASSWORD"])
    elif sys.argv[1] in ("seed", "verify"):
        print("\n".join(sql(user, sys.argv[1] == "seed")))
    else:
        raise SystemExit("Expected seed, verify or api")
