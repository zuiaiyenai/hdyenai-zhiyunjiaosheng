"""Opt-in broker fault tests. Creates and removes only its own random Compose project and schema."""
import contextlib
import json
import os
import secrets
import subprocess
import sys
import tempfile
import time
import uuid
from pathlib import Path

import httpx
from run_local import ROOT, apply_local_settings
from verify_stack import free_port, isolated_db, mysql, service, success, wait


def eventually(check, timeout=240):
    deadline = time.monotonic()+timeout
    while time.monotonic()<deadline:
        if check(): return
        time.sleep(.5)
    raise AssertionError("Timed out waiting for "+check.__name__)


def run():
    ports=set()
    while len(ports)<5: ports.add(free_port())
    amqp,admin,java_port,agent_port,management=ports
    project="fctts-coach-test-"+secrets.token_hex(6)
    assert project.startswith("fctts-coach-test-")
    env=dict(os.environ)
    apply_local_settings(env)
    env.update(COACH_RABBIT_PORT=str(amqp), COACH_RABBIT_MANAGEMENT_PORT=str(admin), COACH_REPORTS_ENABLED="true",
               COACH_RABBIT_PASSWORD=secrets.token_urlsafe(36), COACH_SERVICE_TOKEN=secrets.token_urlsafe(36),
               COACH_JAVA_URL=f"http://127.0.0.1:{java_port}", COACH_AGENT_URL=f"http://127.0.0.1:{agent_port}")
    args=["docker","compose","-p",project,"-f",str(ROOT/"docker-compose.coach.yml")]
    vm_address=None
    if os.getenv("COACH_VERIFY_VMWARE")=="1":
        import vm_broker
        vm_address=vm_broker.guest_address()
    def compose(*action):
        if vm_address:
            vm_broker.compose(vm_address,project,env,*action)
        else:
            subprocess.run([*args,*action],cwd=ROOT,env=env,check=True,timeout=360)
    if not vm_address:
        subprocess.run(["docker","version","--format","{{.Server.Version}}"],check=True,timeout=20)
    try:
        compose("up","-d","--wait","--wait-timeout","120","rabbitmq")
        with isolated_db() as (db,user,pw,dbport),tempfile.TemporaryDirectory() as temp,contextlib.ExitStack() as stack:
            if vm_address: stack.enter_context(vm_broker.test_forward(vm_address,[amqp,admin]))
            path=Path(temp)
            env.update(SPRING_DATASOURCE_URL=f"jdbc:mysql://127.0.0.1:{dbport}/{db}?allowPublicKeyRetrieval=true&useSSL=false",
                       SPRING_DATASOURCE_USERNAME=user,SPRING_DATASOURCE_PASSWORD=pw,JWT_SECRET=secrets.token_urlsafe(48))
            client=stack.enter_context(httpx.Client(timeout=25,trust_env=False))
            broker=stack.enter_context(httpx.Client(base_url=f"http://127.0.0.1:{admin}/api/",auth=("coach",env["COACH_RABBIT_PASSWORD"]),trust_env=False))
            serial=0
            def start_agent():
                nonlocal serial
                serial+=1
                cmd=[sys.executable,"-m","uvicorn","coach:app","--host","127.0.0.1","--port",str(agent_port)]
                proc=stack.enter_context(service(cmd,ROOT/"coach_agent",env,path/f"agent{serial}.log"))
                wait(client,env["COACH_AGENT_URL"]+"/health",200,proc)
                return proc
            def start_java(*options):
                nonlocal serial
                serial+=1
                cmd=["java","-jar",str(next((ROOT/"target").glob("tts-*-SNAPSHOT.jar"))),"--spring.profiles.active=dev",
                     f"--server.port={java_port}",f"--management.server.port={management}","--security.auth.enabled=true",
                     "--app.redis.enabled=false","--coach.reports.retry-seconds=8","--coach.reports.scan-ms=300",
                     "--app.storage.local-root="+str(path/"objects"),"--app.upload-dir="+str(path/"voices"),*options]
                proc=stack.enter_context(service(cmd,ROOT,env,path/f"java{serial}.log"))
                wait(client,env["COACH_JAVA_URL"]+"/coach/sessions",401,proc)
                return proc
            agent=start_agent()
            backend=start_java("--spring.rabbitmq.listener.simple.auto-startup=false","--spring.rabbitmq.dynamic=false")
            base=env["COACH_JAVA_URL"]
            fixture=dict(username="fault_"+secrets.token_hex(6),password=secrets.token_urlsafe(16))
            success(client.post(base+"/auth/register",json=fixture))
            headers={"Authorization":"Bearer "+success(client.post(base+"/auth/login",json=fixture))["accessToken"]}
            def prepared():
                sid=success(client.post(base+"/coach/sessions",json={"scenarioCode":"travel"},headers=headers))["sessionId"]
                sid=str(uuid.UUID(sid))
                # These synthetic already-completed turns isolate report delivery from live chat rate limits.
                key=str(uuid.uuid4())
                for role,content in [("USER","Yesterday I go to the station."),("ASSISTANT","Where did you go next?")]:
                    mysql(f"INSERT INTO {db}.coach_message(id,session_id,user_id,client_message_id,turn_no,role,content,status) SELECT UUID(),id,user_id,'{key}',1,'{role}','{content}','COMPLETED' FROM {db}.coach_session WHERE id='{sid}'")
                mysql(f"UPDATE {db}.coach_session SET current_turn=1 WHERE id='{sid}'")
                return sid
            def finish(sid):
                success(client.post(base+f"/coach/sessions/{sid}/finish",headers=headers))
            def status(sid):
                return mysql(f"SELECT status FROM {db}.coach_report WHERE session_id='{sid}'")
            def complete(sid):
                eventually(lambda:status(sid)=="COMPLETED")
                assert mysql(f"SELECT COUNT(*) FROM {db}.coach_report WHERE session_id='{sid}'")=="1"
            def stop(proc):
                proc.terminate()
                proc.wait(timeout=25)
            # First send to a real exchange with no target queue and no consumer.
            queue="fctts.coach.report"
            assert broker.get("queues/coach/"+queue).status_code==404
            missing=prepared()
            finish(missing)
            eventually(lambda:int(mysql(f"SELECT retry_count FROM {db}.coach_outbox WHERE aggregate_id='{missing}'"))>=1,90)
            assert mysql(f"SELECT COUNT(*) FROM {db}.coach_outbox WHERE aggregate_id='{missing}' AND published_at IS NULL AND status!='SENT'")=="1"
            stop(backend)
            backend=start_java()
            complete(missing)
            print("Unroutable mandatory publish retained and delivered after declaration",flush=True)
            # Pause only the broker created above. Keep it resumable if an assertion fails.
            sid=prepared()
            compose("pause","rabbitmq")
            try:
                finish(sid)
                eventually(lambda:int(mysql(f"SELECT retry_count FROM {db}.coach_outbox WHERE aggregate_id='{sid}'"))>=1,150)
                assert status(sid)=="PENDING"
                assert mysql(f"SELECT status FROM {db}.coach_outbox WHERE aggregate_id='{sid}'")!="SENT"
            finally: compose("unpause","rabbitmq")
            complete(sid)
            eid=mysql(f"SELECT event_id FROM {db}.coach_outbox WHERE aggregate_id='{sid}'")
            snapshot=mysql(f"SELECT SHA2(report_json,256),updated_at FROM {db}.coach_report WHERE session_id='{sid}'")
            def acknowledged():
                stats=success(broker.get("queues/coach/"+queue)).get("message_stats",{})
                return stats.get("ack",0)
            eventually(lambda:acknowledged()>=2,30)
            before_ack=acknowledged()
            published=broker.post("exchanges/coach/amq.default/publish",json={"properties":{"message_id":eid,"delivery_mode":2},
                "routing_key":queue,"payload":json.dumps({"eventId":eid,"sessionId":sid}),"payload_encoding":"string"})
            assert success(published)["routed"]
            eventually(lambda:acknowledged()>before_ack,45)
            assert mysql(f"SELECT SHA2(report_json,256),updated_at FROM {db}.coach_report WHERE session_id='{sid}'")==snapshot
            print("Broker pause/resume and duplicate delivery passed",flush=True)
            # Crash the consumer after its MySQL claim, then await lease recovery and durable redelivery.
            sid=prepared()
            finish(sid)
            eventually(lambda:status(sid)=="PROCESSING",30)
            stop(backend)
            backend=start_java()
            complete(sid)
            print("Consumer termination and restart passed",flush=True)
            # A temporarily unavailable Agent recovers, a prolonged outage consumes all attempts.
            stop(agent)
            sid=prepared()
            finish(sid)
            eventually(lambda:int(mysql(f"SELECT retry_count FROM {db}.coach_report WHERE session_id='{sid}'"))>=1)
            agent=start_agent()
            complete(sid)
            stop(agent)
            sid=prepared()
            finish(sid)
            eventually(lambda:status(sid)=="FAILED")
            assert mysql(f"SELECT retry_count FROM {db}.coach_report WHERE session_id='{sid}'")=="3"
            eventually(lambda:success(broker.get("queues/coach/"+queue+".dead"))["messages_ready"]>=1)
            print("Temporary outage retry and final dead letter passed",flush=True)
    finally:
        compose("down","--volumes","--timeout","10")


def offline():
    """Exercise real Spring listener/publisher startup with a closed, dedicated broker port."""
    ports=set()
    while len(ports)<3: ports.add(free_port())
    java_port,management,closed=ports
    with isolated_db() as (db,user,pw,dbport), tempfile.TemporaryDirectory() as folder:
        env=dict(os.environ,SPRING_DATASOURCE_URL=f"jdbc:mysql://127.0.0.1:{dbport}/{db}?useSSL=false&allowPublicKeyRetrieval=true",
                 SPRING_DATASOURCE_USERNAME=user,SPRING_DATASOURCE_PASSWORD=pw,COACH_REPORTS_ENABLED="true",
                 COACH_RABBIT_PORT=str(closed),COACH_SERVICE_TOKEN=secrets.token_urlsafe(32),JWT_SECRET=secrets.token_urlsafe(48))
        cmd=["java","-jar",str(next((ROOT/"target").glob("tts-*-SNAPSHOT.jar"))),"--spring.profiles.active=dev",
             f"--server.port={java_port}",f"--management.server.port={management}","--app.redis.enabled=false",
             "--security.auth.enabled=true","--coach.reports.scan-ms=300"]
        log=Path(folder)/"backend.log"
        with service(cmd,ROOT,env,log) as backend,httpx.Client(trust_env=False,timeout=10) as client:
            base=f"http://127.0.0.1:{java_port}"
            wait(client,base+"/coach/sessions",401,backend)
            fixture=dict(username="offline_"+secrets.token_hex(5),password=secrets.token_urlsafe(18))
            success(client.post(base+"/auth/register",json=fixture))
            headers={"Authorization":"Bearer "+success(client.post(base+"/auth/login",json=fixture))["accessToken"]}
            sid=str(uuid.UUID(success(client.post(base+"/coach/sessions",json={"scenarioCode":"travel"},headers=headers))["sessionId"]))
            key=str(uuid.uuid4())
            for role,content in [("USER","Hello."),("ASSISTANT","How are you?")]:
                mysql(f"INSERT INTO {db}.coach_message(id,session_id,user_id,client_message_id,turn_no,role,content,status) SELECT UUID(),id,user_id,'{key}',1,'{role}','{content}','COMPLETED' FROM {db}.coach_session WHERE id='{sid}'")
            mysql(f"UPDATE {db}.coach_session SET current_turn=1 WHERE id='{sid}'")
            success(client.post(base+f"/coach/sessions/{sid}/finish",headers=headers))
            eventually(lambda:int(mysql(f"SELECT retry_count FROM {db}.coach_outbox"))>=1,45)
            assert mysql(f"SELECT status FROM {db}.coach_report")=="PENDING"
            assert mysql(f"SELECT COUNT(*) FROM {db}.coach_outbox WHERE status='SENT' OR published_at IS NOT NULL")=="0"
            assert "Coach event delivery deferred" in log.read_text(encoding="utf8",errors="replace")
            print("Enabled Java publisher attempted real AMQP, retained event on connection refusal.")


if __name__=="__main__":
    if sys.argv[1:]==["--offline"]: offline()
    elif not sys.argv[1:]: run()
    else: raise SystemExit("Usage: verify_broker.py [--offline]")
