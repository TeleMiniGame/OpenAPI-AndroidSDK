"""Check the debug-only gameFlow harness on a connected device using the loopback fixture API.

Run component_server.py --port HOST_PORT --log LOG, adb reverse tcp:8766 tcp:HOST_PORT,
install the debug demo (or isolated AAR fixture host), then run this script with that LOG.
"""
import argparse
import json
from pathlib import Path
import re
import subprocess
import time
from xml.etree import ElementTree


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--package", default="com.unite.sdk.demo.customer")
    parser.add_argument("--evidence", required=True, type=Path)
    parser.add_argument("--log", required=True, type=Path)
    args = parser.parse_args()
    args.evidence.mkdir(parents=True, exist_ok=True)
    def adb(*cmd):
        return subprocess.check_output(["adb", "-s", args.serial, *cmd])
    def screen(name):
        (args.evidence / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))
    def wait(predicate, seconds=45):
        end = time.monotonic() + seconds
        while time.monotonic() < end:
            result = predicate()
            if result:
                return result
            time.sleep(0.25)
        raise AssertionError(f"timeout waiting for {case}")
    def dump():
        xml = adb("exec-out", "uiautomator", "dump", "/dev/tty").decode("utf-8", errors="replace")
        return ElementTree.fromstring(xml[xml.index("<?xml"):xml.index("</hierarchy>")+12])
    def nodes():
        return [n for n in dump().iter("node") if re.fullmatch(r"Fixture game-\d+", n.get("content-desc", ""))]
    def tap(node):
        x,y,r,b = map(int,re.findall(r"\d+",node.attrib["bounds"]))
        adb("shell","input","tap",str((x+r)//2),str((y+b)//2))
    def events():
        text = args.log.read_text(encoding="utf-8")[offset:]
        return [json.loads(s) for s in text.splitlines() if s.endswith("}")]
    def states():
        payload = adb("logcat","-d","--pid",pid,"-s","COMPONENT_DEMO:I").decode(errors="replace")
        return re.findall(r"flow state=(\w+) count=(\d+)", payload)

    report = {}
    for case, state, count in [
        ("full","READY",9), ("short","READY",4), ("paging","READY",9),
        ("imagepaging","READY",9), ("empty","EMPTY",0), ("fail","FAILED",0),
        ("imagefail","FAILED",0), ("refresh","READY",9), ("refreshfail","READY",9)
    ]:
        offset = len(args.log.read_text(encoding="utf-8")) if args.log.exists() else 0
        adb("shell","am","start","-S","-W","-n",args.package+"/com.unite.sdk.demo.ComponentsDemoActivity",
            "--es","component","flow","--es","flowCase",case,"--ez","autoload","true")
        pid = adb("shell","pidof",args.package).decode().strip()
        wait(lambda: (state,str(count)) in states())
        icons = nodes()
        ids = [n.get("content-desc") for n in icons]
        assert len(set(ids)) == count and len(ids) == count, (case,ids)
        side = []
        for n in icons:
            x,y,r,b = map(int,re.findall(r"\d+",n.attrib["bounds"]))
            assert r-x == b-y, (case,n.attrib["bounds"])
            side.append((x,y))
        if count == 9:
            assert len({x for x,y in side}) == 3 and len({y for x,y in side}) == 3, (case,side)
        screen("fixture-"+case)
        data = {"initial_state":state,"visible_tiles":ids,"three_by_three": count == 9}
        if case in ("paging","imagepaging"):
            calls = [r for r in events() if r.get("kind") == "slot"]
            assert [c["params"]["page"] for c in calls] == ["1","2"]
            assert calls[1]["params"]["request_id"] and all(c["signature_valid"] for c in calls)
            data["signed_continuation"] = True
        if case == "imagepaging":
            assert ids == [f"Fixture game-{n}" for n in range(11,20)]
        if case.startswith("refresh"):
            tap(next(n for n in dump().iter("node") if n.get("text","").lower() == "refresh"))
            expected = "FAILED" if case == "refreshfail" else "READY"
            wait(lambda: len(states())>=2 and states()[-1] == (expected,"9"))
            after = [n.get("content-desc") for n in nodes()]
            assert len(set(after)) == 9
            assert (after == ids) if case == "refreshfail" else set(after).isdisjoint(ids)
            data["refresh"] = {"state":expected,"tiles":after}
            screen("fixture-"+case+"-after")
        if case == "full":
            wait(lambda: len([r for r in events() if r.get("kind")=="event" and r["path"].endswith("/show")]) >= 9)
            tap(icons[4])
            wait(lambda: any(r.get("kind")=="event" and r["path"].endswith("/click") for r in events()))
            wait(lambda: any(r.get("kind")=="page" and "/en/game/game-5?" in r["path"] for r in events()))
            rows = [r for r in events() if r.get("kind")=="event"]
            shown = [r["params"] for r in rows if r["path"].endswith("/show")]
            click = next(r["params"] for r in rows if r["path"].endswith("/click"))
            assert len(shown)==9 and all(r["signature_valid"] for r in rows)
            assert len({r["session_id"] for r in shown+[click]}) == 1
            assert all(r["slot_id"]=="local-flow-full" for r in shown+[click])
            assert {(r["content_ids"],r["position"]) for r in shown} == {(f"game-{n}",str(n)) for n in range(1,10)}
            assert (click["content_ids"],click["position"]) == ("game-5","5")
            data["event_check"] = "9 unique shows; tap 5 signed click with original slot, session, position; matching game WebView GET"
        report[case] = data
        (args.evidence/"device.json").write_text(json.dumps(report,indent=2),encoding="utf-8")
        print(case,state,count,flush=True)

    # The SDK owns one sequence for both physical views. Test live view geometry and event
    # identities as well as requests, including stale second-page and detach/attach callbacks.
    def pair_states():
        payload = adb("logcat","-d","--pid",pid,"-s","COMPONENT_DEMO:I").decode(errors="replace")
        return re.findall(r"Grid ([12]): (\w+) \((\d+)\)", payload)

    def pair_labels(counts):
        states = [("READY" if n else "EMPTY", str(n)) for n in counts]
        return [(str(i+1), *state) for i,state in enumerate(states)]

    buttons = {}
    for case, counts, pages in [
        ("doublefull",(9,9),2), ("doublepartial",(9,4),2), ("doublefirst",(6,0),1),
        ("doubleempty",(0,0),1), ("doubleduplicates",(9,9),3), ("doublepagefail",(9,9),2),
        ("doublelate",(9,9),2), ("doubledetach",(9,9),2)
    ]:
        offset = len(args.log.read_text(encoding="utf-8"))
        adb("shell","am","start","-S","-W","-n",args.package+"/com.unite.sdk.demo.ComponentsDemoActivity",
            "--ez","dualFlow","true","--es","flowCase",case)
        pid = adb("shell","pidof",args.package).decode().strip()
        if case in ("doublelate","doubledetach"):
            wait(lambda: any(r.get("kind")=="slot" and r["params"].get("page")=="2" for r in events()))
            tap(buttons["refresh" if case=="doublelate" else "reattach"])
        wait(lambda: pair_states()[-2:]==pair_labels(counts))
        if case in ("doublelate","doubledetach"):
            time.sleep(3.0)  # Also observe the superseded HTTP reply after the replacement renders.
            assert pair_states()==pair_labels(counts)
        tree = dump()
        buttons = {n.get("text","").lower():n for n in tree.iter("node") if n.get("class","").endswith("Button")}
        icons = [n for n in tree.iter("node") if re.fullmatch(r"Fixture game-\d+", n.get("content-desc",""))]
        ids = [int(n.get("content-desc").split("-")[-1]) for n in icons]
        assert len(set(ids))==sum(counts)==len(ids),(case,ids)
        assert ids==sorted(ids)
        calls = [r for r in events() if r.get("kind")=="slot"]
        expected_pages = list(range(1,pages+1)) * (2 if case in ("doublelate","doubledetach") else 1)
        assert [int(c["params"]["page"]) for c in calls]==expected_pages,(case,calls)
        assert all(c["signature_valid"] for c in calls)
        sessions = [c["params"]["request_id"] for c in calls if c["params"]["page"]!="1"]
        if case in ("doublelate","doubledetach"):
            assert len(set(sessions))==2 and ids==list(range(201,219))
        elif sessions:
            assert len(set(sessions))==1
        screen("fixture-"+case)
        data = {"counts":counts,"ids_in_display_order":ids,"requested_pages":expected_pages}
        if case=="doubleduplicates":
            wait(lambda: len([r for r in events() if r.get("kind")=="event" and r["path"].endswith("/show")])>=18)
            shown = [r["params"] for r in events() if r.get("kind")=="event" and r["path"].endswith("/show")]
            assert {(r["content_ids"],int(r["position"])) for r in shown}=={(f"game-{i}",i%100) for i in ids}
            data["source_positions"]=[i%100 for i in ids]
        if case=="doublefull":
            wait(lambda: len([r for r in events() if r.get("kind")=="event" and r["path"].endswith("/show")])>=18)
            tap(icons[10])
            wait(lambda: any(r.get("kind")=="page" and f"/en/game/game-{ids[10]}?" in r["path"] for r in events()))
            first_session = sessions[0]
            rows = [r for r in events() if r.get("kind")=="event"]
            shows = [r["params"] for r in rows if r["path"].endswith("/show")]
            clicks = [r["params"] for r in rows if r["path"].endswith("/click")]
            assert len(shows)==18 and len(clicks)==1
            assert all(r["signature_valid"] and r["params"]["session_id"]==first_session and
                       r["params"]["slot_id"]=="local-flow-doublefull" for r in rows)
            assert {(r["content_ids"],int(r["position"])) for r in shows}=={(f"game-{i}",n) for n,i in enumerate(ids,1)}
            assert (clicks[0]["content_ids"],clicks[0]["position"])==(f"game-{ids[10]}","11")
            data["attribution"]="18 distinct show events; second-grid item 2 opened original game, click position 11"
            adb("shell","input","keyevent","4")
            wait(lambda: bool(nodes()))
        if case in ("doublefull","doublepagefail"):
            tap(buttons["refresh"])
            expected = pair_labels(counts) if case=="doublefull" else [("1","FAILED","9"),("2","FAILED","9")]
            wait(lambda: len(pair_states())>=4 and pair_states()[-2:]==expected)
            after = [int(n.get("content-desc").split("-")[-1]) for n in nodes()]
            assert (set(after).isdisjoint(ids) and len(set(after))==18) if case=="doublefull" else after==ids
            data["refresh"]={"counts":counts,"states":[x[1] for x in expected],"ids":after}
            screen("fixture-"+case+"-refresh")
        report[case]=data
        (args.evidence/"device.json").write_text(json.dumps(report,indent=2),encoding="utf-8")
        print(case,counts,flush=True)


if __name__ == "__main__":
    main()
