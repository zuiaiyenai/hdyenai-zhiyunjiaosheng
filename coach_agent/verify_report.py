"""Run the real model/Java/MySQL report and recovery test independently of broker availability."""
import os
import secrets
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

import httpx
from run_local import ROOT, apply_local_settings
from verify_stack import free_port, isolated_db, service, wait


def run():
    env=dict(os.environ)
    apply_local_settings(env)
    port=free_port()
    env.update(COACH_AGENT_URL=f"http://127.0.0.1:{port}",COACH_SERVICE_TOKEN=secrets.token_urlsafe(32))
    with isolated_db() as (db,user,password,dbport), tempfile.TemporaryDirectory() as work:
        env.update(COACH_LIVE_REPORT_DB=f"jdbc:mysql://127.0.0.1:{dbport}/{db}?useSSL=false&allowPublicKeyRetrieval=true",
                   VERIFY_USER=user,VERIFY_PASSWORD=password)
        with service([sys.executable,"-m","uvicorn","coach:app","--host","127.0.0.1","--port",str(port)],
                     ROOT/"coach_agent",env,Path(work)/"agent.log") as agent, httpx.Client(trust_env=False) as client:
            wait(client,env["COACH_AGENT_URL"]+"/health",200,agent)
            result=subprocess.run([shutil.which("mvn"),"-o","-q","-Dtest=CoachReportIntegrationTest","test"],
                                  cwd=ROOT,env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
            for line in result.stdout.decode(errors="replace").splitlines():
                if "corrections validated" in line or line.startswith("[ERROR]"):
                    print(line[:450])
            result.check_returncode()


def verify_history():
    with isolated_db() as (db,user,password,port):
        env=dict(os.environ,COACH_LIVE_REPORT_DB=f"jdbc:mysql://127.0.0.1:{port}/{db}?useSSL=false&allowPublicKeyRetrieval=true",
                 VERIFY_USER=user,VERIFY_PASSWORD=password)
        subprocess.run([shutil.which("mvn"),"-o","-q","-Dtest=CoachHistoryIntegrationTest","test"],cwd=ROOT,env=env,check=True)


if __name__=="__main__":
    if sys.argv[1:]==["--history-only"]: verify_history()
    elif not sys.argv[1:]: run()
    else: raise SystemExit("Usage: verify_report.py [--history-only]")
