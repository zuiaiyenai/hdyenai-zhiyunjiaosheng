"""Browser acceptance with the project's standalone Nginx config and an isolated browser."""
import contextlib
import os
import secrets
import shutil
import subprocess
import time
from pathlib import Path

import httpx
from playwright.sync_api import expect, sync_playwright
from run_local import ROOT
from verify_stack import mysql


@contextlib.contextmanager
def proxy(stack, work, java_port, env):
    home = Path(os.getenv("NGINX_HOME", "D:/code/webaicode/nginx-1.22.0-web"))
    exe = home / "nginx.exe"
    root = work / "proxy"
    (root/"logs").mkdir(parents=True)
    (root/"temp").mkdir()
    port = int(env["COACH_VERIFY_NGINX_PORT"])
    config = (ROOT/"deploy/nginx/conf/nginx-standalone.conf").read_text(encoding="utf8")
    config = config.replace("127.0.0.1:8080", f"127.0.0.1:{port}").replace("127.0.0.1:8081", f"127.0.0.1:{java_port}")
    config = config.replace("root html;", 'root "'+(ROOT/"vs/dist").as_posix()+'";')
    (root/"nginx.conf").write_text(config, encoding="utf8")
    shutil.copy(home/"conf/mime.types",root/"mime.types")
    args = [str(exe), "-p", root.as_posix()+"/", "-c", "nginx.conf"]
    subprocess.run([*args,"-t"],cwd=root,check=True)
    process = subprocess.Popen(args,cwd=root,creationflags=getattr(subprocess,"CREATE_NO_WINDOW",0))
    try:
        base=f"http://127.0.0.1:{port}"
        for _ in range(50):
            try:
                if httpx.get(base,trust_env=False,timeout=1).status_code==200: break
            except httpx.HTTPError: pass
            time.sleep(.2)
        else: raise RuntimeError("Nginx did not serve the Vue build")
        yield base+"/api"
    finally:
        subprocess.run([*args,"-s","quit"],cwd=root,check=True)
        process.wait(timeout=20)


def exercise_browser(base, db, agent_log, env):
    username = "web_"+secrets.token_hex(5)
    password = secrets.token_urlsafe(18)
    httpx.post(base+"/auth/register",json=dict(username=username,password=password),trust_env=False).raise_for_status()
    with sync_playwright() as pw:
        browser=pw.chromium.launch(channel=os.getenv("COACH_BROWSER_CHANNEL","msedge"),headless=True)
        page=browser.new_page()
        page.set_default_timeout(18000)
        errors=[]
        page.on("pageerror",lambda err: errors.append(type(err).__name__))
        page.goto(base.removesuffix("/api"))
        page.get_by_role("button", name="密码登录",exact=True).click()
        page.get_by_placeholder("请输入用户名").fill(username)
        page.get_by_placeholder("请输入密码").fill(password)
        with page.expect_response(lambda r:r.url.endswith("/auth/login")) as login:
            page.locator(".login-submit").click()
        assert login.value.status == 200, f"Browser login HTTP {login.value.status}"
        page.get_by_role("button",name="情景对话",exact=True).click()
        panel=page.locator(".dialogue-workspace")
        expect(panel.locator(".scenario-grid button")).to_have_count(4)
        panel.locator(".scenario-grid button").filter(has_text="旅游").click()
        panel.get_by_role("button",name="开始新练习").click()
        texts=["I'm staying near the station.","I only have one afternoon.","I enjoy walking and local food.",
               "How could I say my first sentence more naturally? Please quote my original sentence first."]
        check_review = bool(os.getenv("COACH_VERIFY_REPORT") or os.getenv("COACH_VERIFY_DIRECT_REPORT"))
        if check_review:
            texts[2]="Yesterday I go to the station and buyed some local food."
        for i,text in enumerate(texts):
            if i==3:
                page.reload()
                expect(panel.locator(".dialogue-timeline .dialogue-turn")).to_have_count(6)
                expect(panel.get_by_text(texts[0],exact=True)).to_be_visible()
            panel.get_by_role("textbox").fill(text)
            with page.expect_response(lambda r:r.url.endswith("/turns")) as sent:
                panel.get_by_role("button",name="发送回答").click()
            assert sent.value.headers["content-type"].startswith("text/event-stream")
            retry=panel.get_by_role("button",name="重试本轮")
            for attempt in range(3):
                expect(panel.get_by_role("button",name="结束练习")).to_be_enabled(timeout=100000)
                if not retry.is_visible(): break
                if attempt==2: raise RuntimeError("Browser generation failed after retry")
                time.sleep(65)
                retry.click()
            rows=panel.locator(".dialogue-timeline .dialogue-turn")
            expect(rows).to_have_count(2*(i+1))
            response=rows.last.locator("p").inner_text()
            assert len(response)>12
            if i==3:
                assert texts[0].lower() in response.replace("’","'").lower()
                first_id=mysql(f"SELECT id FROM {db}.coach_message WHERE role='USER' AND turn_no=1")
                assert f"search_session_turns evidence={[(1,first_id)]}" in agent_log.read_text(encoding="utf8",errors="replace")
            print("Browser Nginx SSE turn",i+1,"completed",flush=True)
        panel.get_by_role("button",name="结束练习").click()
        expect(panel.get_by_text("练习复盘",exact=True)).to_be_visible()
        if os.getenv("COACH_VERIFY_DIRECT_REPORT"):
            assert not os.getenv("COACH_VERIFY_REPORT"), "Select exactly one report delivery path"
            # Explicitly exercise rendering without claiming broker delivery. This is a real model call.
            testenv=dict(env,COACH_LIVE_REPORT_DB=env["SPRING_DATASOURCE_URL"],VERIFY_USER=env["SPRING_DATASOURCE_USERNAME"],
                         VERIFY_PASSWORD=env["SPRING_DATASOURCE_PASSWORD"])
            result=subprocess.run([shutil.which("mvn"),"-o","-q","-Dtest=CoachBrowserReportIntegrationTest","test"],
                                  env=testenv,cwd=ROOT,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
            result.check_returncode()
            print("Direct Java report generation in browser test; broker excluded",flush=True)
        if check_review:
            expect(panel.get_by_text("下次练习目标",exact=True)).to_be_visible(timeout=240000)
            assert mysql(f"SELECT COUNT(*) FROM {db}.coach_report WHERE status='COMPLETED'")=="1"
        else:
            expect(panel.get_by_text("复盘报告生成中…")).to_be_visible()
        page.reload()
        expect(panel.get_by_text("练习复盘",exact=True)).to_be_visible()
        if check_review:
            expect(panel.get_by_text("下次练习目标",exact=True)).to_be_visible()
            expect(panel.locator("blockquote").filter(has_text=texts[2]).first).to_be_visible()
            print("Persisted Chinese review, correction and goals visible after browser reload",flush=True)
        if os.getenv("COACH_VERIFY_REPORT"):
            assert mysql(f"SELECT COUNT(*) FROM {db}.coach_outbox WHERE status='SENT' AND published_at IS NOT NULL")=="1"
            valid=mysql(f"""SELECT COUNT(*),COUNT(m.id) FROM {db}.coach_report r
                JOIN JSON_TABLE(r.report_json, '$.corrections[*]' COLUMNS(
                    mid VARCHAR(36) PATH '$.messageId', original TEXT PATH '$.original')) c ON TRUE
                LEFT JOIN {db}.coach_message m ON m.id=c.mid AND m.session_id=r.session_id
                AND m.user_id=r.user_id AND m.role='USER' AND BINARY m.content=BINARY c.original""")
            total,matched=map(int,valid.split())
            assert total==matched and total>0
            print("Confirmed outbox and exact database quotations:",matched,flush=True)
        assert not errors,errors
        print("Browser login, scene, four SSE turns, reload, stored evidence and finish passed.",flush=True)
        browser.close()
