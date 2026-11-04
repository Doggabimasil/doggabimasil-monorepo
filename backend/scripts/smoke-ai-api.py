#!/usr/bin/env python3
"""Run a loopback-only jar smoke test with synthetic authentication/data. No Gemini calls."""
import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import sqlite3
import subprocess
import time
import urllib.error
import urllib.request
import uuid


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--java",default=shutil.which("java"))
    p.add_argument("--jar",default="build/libs/server-0.0.1-SNAPSHOT.jar")
    p.add_argument("--output-dir",required=True)
    args=p.parse_args()
    out=Path(args.output_dir).resolve();out.mkdir(parents=True,exist_ok=False)
    jar=Path(args.jar).resolve()
    if not args.java or not jar.is_file():p.error("Build the jar and provide Java 17")
    with socket.socket() as port_socket:
        port_socket.bind(("127.0.0.1",0));port=port_socket.getsockname()[1]
    token=secrets.token_hex(32);hmac=secrets.token_hex(32)
    env={**os.environ,"AI_DEMO_ENABLED":"true","AI_DEMO_TOKEN":token,"AI_REQUEST_HMAC_KEY":hmac,
         "AI_DEMO_DB_PATH":str(out/"synthetic.db"),"AI_RAG_MODE":"fixture"}
    env.pop("GEMINI_API_KEY",None)
    url=f"http://127.0.0.1:{port}/api/v1/ai"
    opener=urllib.request.build_opener(urllib.request.ProxyHandler({}))
    report={"test_kind":"actual_http_synthetic_jar_smoke","started_at":datetime.now(timezone.utc).isoformat(),
            "gemini_calls":0,"real_firebase_authentication":False,"real_site_verification":False,"checks":[]}
    log=(out/"server.log").open("wb")
    proc=None

    def call(method,path,body=None,auth=True):
        headers={"Content-Type":"application/json"}
        if auth:headers["Authorization"]="Bearer "+token
        data=None if body is None else json.dumps(body).encode()
        if method=="POST" and body is None:data=b""
        req=urllib.request.Request(url+path,data=data,method=method,headers=headers)
        try:
            with opener.open(req,timeout=3) as r:return r.status,json.loads(r.read())
        except urllib.error.HTTPError as r:return r.code,json.loads(r.read())

    def check(name,condition):
        report["checks"].append({"name":name,"passed":bool(condition)})
        if not condition:raise AssertionError(name)

    def start():
        nonlocal proc
        proc=subprocess.Popen([args.java,"-jar",str(jar),"--spring.profiles.active=local,ai-demo",
                               f"--server.port={port}"],env=env,stdout=log,stderr=subprocess.STDOUT)
        end=time.monotonic()+25
        while time.monotonic()<end:
            if proc.poll() is not None:raise RuntimeError("Server failed to start; inspect sanitized local log")
            try:
                status,_=call("GET","/questions/"+str(uuid.uuid4()))
                if status==404:return
            except (OSError,ValueError):pass
            time.sleep(.1)
        raise RuntimeError("Server startup timed out")

    def stop():
        nonlocal proc
        if proc and proc.poll() is None:
            proc.terminate()
            try:proc.wait(timeout=10)
            except subprocess.TimeoutExpired:proc.kill();proc.wait(timeout=3)
        proc=None

    context,session=str(uuid.uuid4()),str(uuid.uuid4())
    def question(text):
        return {"clientRequestId":str(uuid.uuid4()),"contextId":context,"chatSessionId":session,
                "siteId":"JEONGNEUNG","storyId":"demo-jeongneung-story","question":text,
                "presence":{"latitude":37.000123,"longitude":127.0,"accuracyMeters":10,
                            "measuredAt":datetime.now(timezone.utc).isoformat()},"recentTurns":[]}
    def await_result(id):
        end=time.monotonic()+5
        while time.monotonic()<end:
            status,value=call("GET","/questions/"+id)
            if status!=200:raise AssertionError("Result lookup failed")
            if value["state"]!="PROCESSING":return value
            time.sleep(.03)
        raise AssertionError("Result lookup timed out")

    try:
        start()
        check("unauthenticated request is rejected",call("GET","/questions/"+str(uuid.uuid4()),auth=False)[0]==401)
        first_body=question("synthetic-question-sentinel")
        status,first=call("POST","/questions",first_body)
        check("question accepted",status==202)
        first=await_result(first["requestId"])
        check("result waits for receipt",first["state"]=="DELIVERY_PENDING" and first["questionCharge"]=="PENDING")
        status,same=call("POST","/questions",first_body)
        check("duplicate request reuses operation",status==202 and same["requestId"]==first["requestId"])
        for _ in range(2):status,done=call("POST","/questions/"+first["requestId"]+"/receipts",{"deliveryId":first["deliveryId"]})
        check("receipt is idempotent",status==200 and done["questionCharge"]=="CHARGED")
        client_run=subprocess.run([shutil.which("python3"),str(Path(__file__).with_name("ai_api_client.py")),
            "--base-url",f"http://127.0.0.1:{port}"],input=json.dumps(first_body),text=True,
            capture_output=True,env={**os.environ,"AI_API_TOKEN":token},timeout=5)
        client_result=json.loads(client_run.stdout)
        check("handoff CLI reuses completed request",client_run.returncode==0
              and client_result["response"]["requestId"]==first["requestId"]
              and client_result["response"]["questionCharge"]=="CHARGED")
        check("handoff CLI never prints authentication token",token not in client_run.stdout+client_run.stderr)
        changed={**first_body,"question":"different-question"}
        check("same request id cannot change question",call("POST","/questions",changed)[0]==409)
        status,second=call("POST","/questions",question("fixture:abstain"));check("abstention accepted",status==202)
        second=await_result(second["requestId"])
        check("abstention has no sources or voice",second["result"]["status"]=="INSUFFICIENT_EVIDENCE"
              and not second["result"]["sources"] and not second["result"]["voiceEligible"])
        status,third=call("POST","/questions",question("fixture:bad-source"));check("invalid-source operation accepted",status==202)
        third=await_result(third["requestId"])
        check("invalid source is failure without charge",third["state"]=="FAILED" and third["result"] is None and third["questionCharge"]=="NOT_CHARGED")
        status,limited=call("POST","/questions",question("fourth-operation"))
        check("three generation requests per minute enforced",status==429 and limited["error"]["code"]=="AI_RATE_LIMIT")
        stop();start()
        status,lost=call("GET","/questions/"+second["requestId"])
        check("restart releases undelivered reservation",status==200 and lost["state"]=="RESULT_UNAVAILABLE" and lost["questionCharge"]=="NOT_CHARGED")
        status,completed=call("GET","/questions/"+first["requestId"])
        check("restart does not regenerate completed answer",status==200 and completed["state"]=="COMPLETED" and completed["result"] is None and completed["questionCharge"]=="CHARGED")
        with sqlite3.connect(out/"synthetic.db") as conn:
            for table in ("ai_question_requests","ai_question_daily_usage","ai_generation_attempts","ai_generation_monthly_usage"):
                rows=json.dumps(conn.execute("SELECT * FROM "+table).fetchall(),ensure_ascii=False)
                check(table+" excludes private raw fields",all(s not in rows for s in ("synthetic-question-sentinel",token,hmac,"37.000123")))
            check("only one confirmed question charged",conn.execute("SELECT charged,reserved FROM ai_question_daily_usage WHERE uid='ai-demo-user'").fetchone()==(1,0))
        report["status"]="passed"
    except Exception as failure:
        report["status"]="failed";report["error_type"]=type(failure).__name__
        raise
    finally:
        stop();log.close()
        logs=(out/"server.log").read_text(errors="replace")
        report["logs_exclude_token_and_hmac"]=token not in logs and hmac not in logs
        if not report["logs_exclude_token_and_hmac"]:report["status"]="failed"
        report["finished_at"]=datetime.now(timezone.utc).isoformat()
        (out/"result.json").write_text(json.dumps(report,ensure_ascii=False,indent=2)+"\n")
        print(json.dumps({"status":report["status"],"checks":len(report["checks"]),"result_file":str(out/"result.json")}))
        if report["status"]!="passed":raise RuntimeError("HTTP smoke or privacy check failed")


if __name__=="__main__":main()
