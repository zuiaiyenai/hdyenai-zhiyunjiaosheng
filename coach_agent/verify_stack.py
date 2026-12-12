"""Opt-in end-to-end check. Creates a new private verification schema; real Kimi calls are billed."""
import concurrent.futures
import contextlib
import json
import os
import re
import secrets
import socket
import subprocess
import sys
import tempfile
import time
from pathlib import Path

import httpx
from run_local import ROOT, apply_local_settings


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1",0))
        return sock.getsockname()[1]


def mysql(sql):
    defaults = Path(os.environ["COACH_VERIFY_MYSQL_DEFAULTS"]).resolve(strict=True)
    result = subprocess.run(["mysql", "--defaults-file="+str(defaults), "-BN"],input=sql.encode(),
                            capture_output=True,timeout=90)
    if result.returncode:
        codes=re.findall(rb"ERROR (\d+)",result.stderr)
        raise RuntimeError(f"MySQL verification error {codes}")
    return result.stdout.decode().strip()


@contextlib.contextmanager
def isolated_db():
    suffix=secrets.token_hex(6)
    db="tts_coach_verify_"+suffix
    user="coachv_"+suffix
    pw=secrets.token_urlsafe(30)
    port=int(mysql("SELECT @@port"))
    if port != 3309:
        raise RuntimeError("Verification requires the dedicated coach instance on port 3309")
    mysql(f"CREATE DATABASE {db} CHARACTER SET utf8mb4;")
    try:
        mysql(f"CREATE USER '{user}'@'localhost' IDENTIFIED BY '{pw}';")
        try:
            mysql(f"GRANT ALL ON {db}.* TO '{user}'@'localhost'")
            yield db,user,pw,port
        finally:
            mysql(f"DROP USER '{user}'@'localhost'")
    finally:
        mysql(f"DROP DATABASE {db}")


@contextlib.contextmanager
def service(cmd,cwd,env,path):
    with path.open("wb") as log:
        proc=subprocess.Popen(cmd,cwd=cwd,env=env,stdout=log,stderr=subprocess.STDOUT,stdin=subprocess.DEVNULL,
                              creationflags=getattr(subprocess,"CREATE_NO_WINDOW",0))
        try: yield proc
        finally:
            if proc.poll() is None:
                proc.terminate()
                proc.wait(timeout=25)


def wait(client, url, status, process):
    for _ in range(150):
        if process.poll() is not None: break
        try:
            if client.get(url, timeout=2).status_code==status: return
        except httpx.HTTPError: pass
        time.sleep(.5)
    raise RuntimeError(f"Service readiness failed at {url}")


def events(response):
    response.raise_for_status()
    result=[]
    for block in re.split(r"\r?\n\r?\n",response.text):
        fields=dict(line.split(":",1) for line in block.splitlines() if ":" in line)
        if "event" in fields and "data" in fields:
            result.append((fields["event"].strip(),json.loads(fields["data"])))
    return result


def success(response):
    response.raise_for_status()
    return response.json()


def exercise(client,base,db,agent_log):
    import uuid
    def account():
        fixture={"username":"cv_"+secrets.token_hex(5),"password":secrets.token_urlsafe(18)}
        success(client.post(base+"/auth/register",json=fixture))
        return {"Authorization":"Bearer "+success(client.post(base+"/auth/login",json=fixture))["accessToken"]}
    owner,other=account(),account()
    sessions=base+"/coach/sessions"
    assert client.get(sessions).status_code==401
    sid=success(client.post(sessions,headers=owner,json={"scenarioCode":"travel"}))["sessionId"]
    api=sessions+"/"+sid
    assert client.get(api,headers=other).status_code in (403,404)
    assert not success(client.get(sessions,headers=other))
    assert client.post(base+"/internal/coach/search",json={"session_id":sid,"keyword":"","limit":1}).status_code in (401,403)
    texts=["I'm staying near the station.","I only have one afternoon.","I enjoy walking and local food.",
           "How could I say my first sentence more naturally? Please quote my original sentence first."]
    first=None
    for i,text in enumerate(texts):
        body={"clientMessageId":str(uuid.uuid4()),"content":text}
        if i==0:
            first=body
            with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                pending=pool.submit(client.post,api+"/turns",headers=owner,json=body)
                for _ in range(100):
                    if success(client.get(api,headers=owner))["messages"]: break
                    time.sleep(.05)
                dup=events(client.post(api+"/turns",headers=owner,json=body))
                assert dup[0][1]["status"] in ("GENERATING","COMPLETED")
                if dup[0][1]["status"]=="GENERATING":
                    assert client.post(api+"/turns",headers=owner,json=dict(body,clientMessageId=str(uuid.uuid4()))).status_code==409
                response=pending.result()
        else:
            response=client.post(api+"/turns",headers=owner,json=body)
        stream=events(response)
        for attempt in range(2):
            if not stream or stream[-1] != ("error", {"code": "model_rate_limited"}):
                break
            saved=success(client.get(api,headers=owner))["messages"]
            assert len(saved)==2*(i+1)
            student, assistant=saved[-2:]
            assert student["content"]==text and student["status"]=="COMPLETED"
            assert assistant["status"]=="FAILED" and assistant["content"]==""
            assert student["clientMessageId"]==assistant["clientMessageId"]==body["clientMessageId"]
            print("Provider rate limit; retained original pair, retrying same ID after cooldown.",flush=True)
            time.sleep(65*(attempt+1))
            stream=events(client.post(api+"/turns",headers=owner,json=dict(body,retry=True)))
        assert stream and stream[0][0]=="message_started" and stream[-1][0]=="message_completed",[(name,x.get("code")) for name,x in stream]
        words="".join(d["text"] for name,d in stream if name=="token")
        assert words==stream[-1][1]["content"] and words.strip()
        print("Real turn",i+1,"stream fragments",len(stream)-2,"reply",words[:650],flush=True)
        if i==3:
            assert texts[0].lower() in words.replace("’","'").lower()
            original = success(client.get(api,headers=owner))["messages"][0]
            evidence = f"search_session_turns evidence={[(1, original['messageId'])]}"
            assert evidence in agent_log.read_text(encoding="utf8",errors="replace"), "First stored message ID missing from Java tool response"
        saved=success(client.get(api,headers=owner))
        assert len(saved["messages"])==2*(i+1) and saved["messages"][-1]["content"]==words
    replay=events(client.post(api+"/turns",headers=owner,json=first))
    assert [kind for kind,data in replay]==["message_started","message_completed"]
    assert len(success(client.get(api,headers=owner))["messages"])==8
    assert client.post(api+"/turns",headers=owner,json=dict(first,content="different")).status_code==409
    assert success(client.post(api+"/finish",headers=owner))["status"] in ("PENDING","PROCESSING","COMPLETED")
    success(client.post(api+"/finish",headers=owner))
    assert mysql(f"SELECT COUNT(*) FROM {db}.coach_report")=="1"
    assert mysql(f"SELECT COUNT(*) FROM {db}.coach_outbox")=="1"
    assert client.get(api+"/report",headers=other).status_code in (403,404)
    return api,owner


def run():
    ports=set()
    while len(ports)<4: ports.add(free_port())
    java_port,agent_port,management,nginx_port=ports
    jar=next((ROOT/"target").glob("tts-*-SNAPSHOT.jar"))
    with isolated_db() as (db,user,pw,dbport), tempfile.TemporaryDirectory(prefix="coach-live-") as temp:
        work=Path(temp)
        env=dict(os.environ)
        apply_local_settings(env)
        env.update(COACH_SERVICE_TOKEN=secrets.token_urlsafe(32),COACH_JAVA_URL=f"http://127.0.0.1:{java_port}",
                   COACH_AGENT_URL=f"http://127.0.0.1:{agent_port}",SPRING_DATASOURCE_URL=f"jdbc:mysql://127.0.0.1:{dbport}/{db}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai",
                   SPRING_DATASOURCE_USERNAME=user,SPRING_DATASOURCE_PASSWORD=pw,JWT_SECRET=secrets.token_urlsafe(48))
        env["COACH_REPORTS_ENABLED"]="false"
        if os.getenv("COACH_VERIFY_REPORT"):
            if not os.getenv("COACH_VERIFY_NGINX"): raise ValueError("Use COACH_VERIFY_NGINX for the browser report run")
            env["COACH_REPORTS_ENABLED"]="true"
            env["COACH_REPORTS_QUEUE"]="fctts.coach.verify.browser"
        env["COACH_VERIFY_NGINX_PORT"] = str(nginx_port)
        env["CORS_ALLOWED_ORIGINS"] = f"http://127.0.0.1:{nginx_port}"
        java=["java","-jar",str(jar),"--spring.profiles.active=dev",f"--server.port={java_port}",f"--management.server.port={management}",
              "--coach.agent.url="+env["COACH_AGENT_URL"],"--security.auth.enabled=true","--app.redis.enabled=false",
              "--app.storage.local-root="+str(work/"objects"),"--app.upload-dir="+str(work/"voices")]
        with contextlib.ExitStack() as stack, httpx.Client(trust_env=False,timeout=90) as client:
            agent=stack.enter_context(service([sys.executable,"-m","uvicorn","coach:app","--host","127.0.0.1","--port",str(agent_port),"--no-access-log"],ROOT/"coach_agent",env,work/"agent.log"))
            backend=stack.enter_context(service(java,ROOT,env,work/"java.log"))
            try:
                wait(client,env["COACH_AGENT_URL"]+"/health",200,agent)
                wait(client,env["COACH_JAVA_URL"]+"/coach/sessions",401,backend)
                base=env["COACH_JAVA_URL"]
                # A project Nginx location can be supplied by the integration runner below.
                if os.getenv("COACH_VERIFY_NGINX"):
                    from verify_nginx import proxy
                    base=stack.enter_context(proxy(stack,work,java_port,env))
                    from verify_nginx import exercise_browser
                    exercise_browser(base,db,work/"agent.log",env)
                    return
                api,owner=exercise(client,base,db,work/"agent.log")
                print("Restored sessions; concurrent send, replay, ownership and atomic finish passed.",flush=True)
            except BaseException:
                for filename in ("java.log","agent.log"):
                    lines=(work/filename).read_text(encoding="utf8",errors="replace").splitlines()
                    types=re.findall(r"[A-Za-z.]+(?:Exception|Error)(?=[:\\s])","\n".join(lines))
                    print(filename,"error classes",types[-6:],flush=True)
                raise


if __name__=="__main__":run()
