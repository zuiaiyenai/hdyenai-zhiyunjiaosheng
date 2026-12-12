"""Start the dedicated VMware guest, its RabbitMQ Compose service and Windows loopback forwards."""
import argparse
import contextlib
import ipaddress
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import time

ROOT = Path(__file__).resolve().parent.parent
VMX = Path(os.getenv("COACH_VM_PATH", r"D:\VMware\FcttsCoachRabbit\FcttsCoachRabbit\FcttsCoachRabbit.vmx"))
VMRUN = Path(os.getenv("COACH_VMRUN", r"C:\Program Files (x86)\VMware\VMware Workstation\vmrun.exe"))
IDENTITY = Path.home()/".ssh"/"fctts-coach-vm"
KNOWN_HOSTS = IDENTITY.with_name("fctts-coach-known-hosts")
PID_FILE = IDENTITY.with_name("fctts-coach-forward.pid")


def guest_address():
    command = [str(VMRUN), "-T", "ws"]
    running = subprocess.check_output(command+["list"], text=True)
    if os.path.normcase(str(VMX)) not in {os.path.normcase(v.strip()) for v in running.splitlines()}:
        subprocess.run(command+["start", str(VMX), "nogui"], check=True, timeout=150)
    address = subprocess.check_output(command+["getGuestIPAddress", str(VMX), "-wait"], text=True, timeout=150).strip()
    return str(ipaddress.IPv4Address(address))


def ssh(address):
    return ["ssh","-o","BatchMode=yes","-o","IdentitiesOnly=yes","-o","ConnectTimeout=12",
            "-o","StrictHostKeyChecking=yes","-o","HostKeyAlias=fctts-coach-rabbit-vm","-o",f"UserKnownHostsFile={KNOWN_HOSTS}",
            "-i",str(IDENTITY),f"coachvm@{address}"]


def compose(address, project, settings, *action):
    if not re.fullmatch(r"fctts-coach(?:-test-[0-9a-f]{12})?",project):
        raise ValueError("Unexpected Compose project")
    # Only the three RabbitMQ variables are passed into the guest. Keep them out of command arguments.
    env = {name:settings[name] for name in ("COACH_RABBIT_PASSWORD","COACH_RABBIT_PORT","COACH_RABBIT_MANAGEMENT_PORT")}
    remote = """import json,os,subprocess,sys
data=json.load(sys.stdin)
cmd=['docker','compose','-p',sys.argv[1],'-f','-',*sys.argv[2:]]
sys.exit(subprocess.run(cmd,input=data['compose'].encode(),env=dict(os.environ,**data['env'])).returncode)
"""
    payload = json.dumps({"compose":(ROOT/"docker-compose.coach.yml").read_text(encoding="utf8"),"env":env})
    subprocess.run(ssh(address)+[shlex.join(["python3","-c",remote,project,*action])],input=payload.encode(),check=True,timeout=600)


def owns_listeners(pid, ports):
    output=subprocess.check_output(["netstat","-ano","-p","tcp"],encoding="ascii",errors="replace")
    endpoints={fields[1] for line in output.splitlines() if len(fields:=line.split())==5
               and fields[0]=="TCP" and fields[2]=="0.0.0.0:0" and fields[4]==str(pid)}
    return all(f"127.0.0.1:{p}" in endpoints for p in ports)


def open_forward(address, ports):
    args = ssh(address)
    target = args.pop()
    args += ["-N","-o","ExitOnForwardFailure=yes","-o","ServerAliveInterval=20","-o","ServerAliveCountMax=3"]
    for p in ports:
        args += ["-L",f"127.0.0.1:{p}:127.0.0.1:{p}"]
    args.append(target)
    proc=subprocess.Popen(args,stdin=subprocess.DEVNULL,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,
                          creationflags=getattr(subprocess,"CREATE_NO_WINDOW",0))
    try:
        for _ in range(60):
            if proc.poll() is not None:
                raise RuntimeError("SSH port forward failed; check port ownership and host key")
            if owns_listeners(proc.pid,ports):
                return proc
            time.sleep(.2)
        raise RuntimeError("SSH forwarding did not become ready")
    except BaseException:
        if proc.poll() is None: proc.terminate()
        proc.wait(timeout=10)
        raise


@contextlib.contextmanager
def test_forward(address, ports):
    proc = open_forward(address,ports)
    try: yield
    finally:
        proc.terminate()
        proc.wait(timeout=10)


def current_forward(address, ports):
    if not PID_FILE.is_file(): return False
    pid = PID_FILE.read_text().strip()
    if not pid.isdigit(): return False
    query = f"(Get-CimInstance Win32_Process -Filter 'ProcessId={pid}').CommandLine"
    result = subprocess.run(["powershell","-NoProfile","-Command",query],capture_output=True,text=True)
    line = result.stdout.lower()
    expected = ["ssh",str(IDENTITY).lower(),f"coachvm@{address}"]+[f"127.0.0.1:{p}:127.0.0.1:{p}" for p in ports]
    return all(x in line for x in expected) and owns_listeners(pid,ports)


def start():
    cfg={}
    for line in (ROOT/"config/.env.coach").read_text(encoding="utf-8-sig").splitlines():
        k,sep,v=line.partition("=")
        if sep and k.startswith("COACH_RABBIT_"): cfg[k]=v.strip()
    for k,v in os.environ.items():
        if k.startswith("COACH_RABBIT_"): cfg[k]=v
    cfg.setdefault("COACH_RABBIT_PORT","5678")
    cfg.setdefault("COACH_RABBIT_MANAGEMENT_PORT","15678")
    ports=[int(cfg[k]) for k in ("COACH_RABBIT_PORT","COACH_RABBIT_MANAGEMENT_PORT")]
    address=guest_address()
    compose(address,"fctts-coach",cfg,"up","-d","--wait","--wait-timeout","150","rabbitmq")
    if not current_forward(address,ports):
        proc=open_forward(address,ports)
        PID_FILE.write_text(str(proc.pid),encoding="ascii")
    print(f"VMware RabbitMQ {address}; Windows AMQP 127.0.0.1:{ports[0]}, management 127.0.0.1:{ports[1]}")


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action",choices=["start"])
    parser.parse_args()
    start()
