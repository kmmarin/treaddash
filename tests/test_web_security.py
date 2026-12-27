"""Security regression tests for the phone dashboard (bridge/treaddash_web.py + webguard.py), run over real HTTP."""
import base64, http.client, ipaddress, json, os, re, socket, threading, time, unittest
from http.server import ThreadingHTTPServer
from unittest.mock import MagicMock, patch

import tests
import treaddash_config as tc
import treaddash_web as web
import webguard


class WebSecurity(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.srv = ThreadingHTTPServer(("127.0.0.1", 0), web.H)
        cls.port = cls.srv.server_address[1]
        threading.Thread(target=cls.srv.serve_forever, daemon=True).start()
        cls.tcx = sorted(f for f in os.listdir(os.path.join(tests.DATA, "tcx")) if f.endswith(".tcx"))[0]

    @classmethod
    def tearDownClass(cls):
        cls.srv.shutdown()
        cls.srv.server_close()

    def req(self, method, path, body=None, headers=None):
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)
        c.request(method, path, body=body, headers=headers or {})
        r = c.getresponse()
        data = r.read()
        c.close()
        return r, data

    def post(self, path, obj, origin="https://localhost", ctype="application/json"):
        h = {"Content-Type": ctype}
        if origin:
            h["Origin"] = origin
        return self.req("POST", path, json.dumps(obj).encode(), h)

    # ---- page, CSP, headers
    def test_download_is_not_cached(self):
        r, _ = self.req("GET", "/w/" + self.tcx)
        self.assertEqual(r.status, 200)
        self.assertEqual(r.getheader("Cache-Control"), "no-store")

    def test_post_requires_json_media_type(self):
        r, _ = self.post("/api/user", {"user": "runner3"}, ctype="application/json-invalid")
        self.assertEqual(r.status, 403)

    def test_page_csp_allows_only_external_same_origin_scripts(self):
        r, data = self.req("GET", "/")
        self.assertEqual(r.status, 200)
        csp = r.getheader("Content-Security-Policy")
        script_src = re.search(r"script-src ([^;]+)", csp).group(1)
        self.assertNotIn("unsafe-inline", csp)
        self.assertIn("style-src 'self'", csp)
        for part in ("default-src 'none'", "frame-ancestors 'none'", "base-uri 'none'", "form-action 'none'"):
            self.assertIn(part, csp)
        page = data.decode("utf-8")
        self.assertEqual(script_src, "'self'")
        self.assertEqual(re.findall(r"<script[^>]*>.*?</script>", page, re.S),
                         ['<script src="/dashboard.js"></script>'])
        self.assertNotRegex(page, r"<style|\sstyle=|\son[a-z]+=")
        css_response, css = self.req("GET", "/dashboard.css")
        self.assertEqual((css_response.status, css_response.getheader("Content-Type")), (200, "text/css; charset=utf-8"))
        self.assertIn(b"#hist,#detail,#delsec{display:none}", css)
        self.assertIn('data-default-user="runner1"', page)
        script_response, script = self.req("GET", "/dashboard.js")
        self.assertEqual(script_response.status, 200)
        self.assertEqual(script_response.getheader("Content-Type"), "text/javascript; charset=utf-8")
        self.assertIn(b"document.body.dataset.defaultUser", script)
        self.assertEqual(r.getheader("X-Content-Type-Options"), "nosniff")
        self.assertIn("max-age=", r.getheader("Strict-Transport-Security"))
        self.assertNotIn("Python", r.getheader("Server"))

    def test_page_builds_dom_with_textcontent(self):
        page = self.req("GET", "/dashboard.js")[1].decode("utf-8")
        self.assertNotRegex(page, r"\.innerHTML\s*=|outerHTML|insertAdjacentHTML|document\.write|eval\(")

    # ---- path traversal / fixed file patterns
    def test_download_only_fixed_names(self):
        r, data = self.req("GET", "/w/" + self.tcx)
        self.assertEqual(r.status, 200)
        self.assertIn("attachment", r.getheader("Content-Disposition"))
        for p in ("/w/../config.json", "/w/..%2f..%2fconfig.json", "/w/%2e%2e/meta.json", "/w/" + self.tcx + "/..",
                  "/w/" + self.tcx.replace(".tcx", ".json"), "/w/", "/w//etc/passwd", "/w/" + self.tcx + "%00"):
            self.assertEqual(self.req("GET", p)[0].status, 404, p)

    def test_detail_and_records_reject_odd_input(self):
        self.assertEqual(self.req("GET", "/detail.json?file=" + self.tcx)[0].status, 200)
        for q in ("../config.json", "..%2Fconfig.json", self.tcx + "/../x", ""):
            self.assertEqual(self.req("GET", "/detail.json?file=" + q)[0].status, 404, q)
        self.assertEqual(self.req("GET", "/records.json?user=../x")[0].status, 404)
        self.assertEqual(self.req("GET", "/records.json?user=runner1")[0].status, 200)

    # ---- CSRF / Origin / size / content type
    def test_post_needs_same_origin_json(self):
        body = {"file": self.tcx, "user": "runner2"}
        self.assertEqual(self.post("/api/tag", body, origin=None)[0].status, 403)
        self.assertEqual(self.post("/api/tag", body, origin="https://evil.example")[0].status, 403)
        self.assertEqual(self.post("/api/tag", body, origin="null")[0].status, 403)
        self.assertEqual(self.post("/api/tag", body, ctype="text/plain")[0].status, 403)
        self.assertEqual(self.post("/api/tag", body, ctype="application/x-www-form-urlencoded")[0].status, 403)
        self.assertEqual(self.post("/api/tag", body)[0].status, 200)
        hist = json.loads(self.req("GET", "/history.json")[1])
        self.assertEqual([w["user"] for w in hist["items"] if w["file"] == self.tcx], ["runner2"])

    def test_post_limits_and_validation(self):
        big = {"file": self.tcx, "pad": "x" * 2000}
        self.assertEqual(self.post("/api/tag", big)[0].status, 400)
        self.assertEqual(self.post("/api/tag", {"file": self.tcx, "user": "nobody"})[0].status, 400)
        self.assertEqual(self.post("/api/tag", {"file": "../../etc/passwd", "user": "runner1"})[0].status, 404)
        self.assertEqual(self.post("/api/user", {"user": "<img src=x onerror=alert(1)>"})[0].status, 400)
        self.assertEqual(self.post("/api/user", {"user": "Runner"})[0].status, 400)
        self.assertEqual(self.post("/api/nope", {"file": self.tcx})[0].status, 404)
        r, _ = self.req("POST", "/api/tag", b"{not json", {"Content-Type": "application/json", "Origin": "https://localhost"})
        self.assertEqual(r.status, 400)

    def test_soft_delete_and_restore(self):
        self.assertEqual(self.post("/api/delete", {"file": self.tcx})[0].status, 200)
        self.assertTrue(os.path.isfile(os.path.join(tests.DATA, "tcx", self.tcx)))       # nothing erased
        hist = json.loads(self.req("GET", "/history.json")[1])
        self.assertTrue([w for w in hist["items"] if w["file"] == self.tcx][0]["deleted"])
        self.assertEqual(self.post("/api/restore", {"file": self.tcx})[0].status, 200)

    # ---- network allow-list and optional login
    def test_network_allow_list(self):
        saved = tc.CFG["_networks"]
        try:
            tc.CFG["_networks"] = [ipaddress.ip_network("192.0.2.0/24")]
            self.assertEqual(self.req("GET", "/")[0].status, 403)
            self.assertEqual(self.req("GET", "/state.json")[0].status, 403)
            self.assertEqual(self.post("/api/tag", {"file": self.tcx, "user": "runner1"})[0].status, 403)
        finally:
            tc.CFG["_networks"] = saved
        self.assertEqual(self.req("GET", "/")[0].status, 200)

    def test_basic_auth(self):
        saved = (tc.CFG["auth_user"], tc.CFG["auth_password_hash"])
        try:
            tc.CFG["auth_user"], tc.CFG["auth_password_hash"] = "me", tc.hash_password("a long passphrase", 10000)
            r, _ = self.req("GET", "/")
            self.assertEqual(r.status, 401)
            self.assertIn("Basic", r.getheader("WWW-Authenticate"))
            self.assertEqual(self.req("GET", "/dashboard.js")[0].status, 401)
            bad = "Basic " + base64.b64encode(b"me:wrong").decode()
            self.assertEqual(self.req("GET", "/", headers={"Authorization": bad})[0].status, 401)
            good = "Basic " + base64.b64encode(b"me:a long passphrase").decode()
            self.assertEqual(self.req("GET", "/", headers={"Authorization": good})[0].status, 200)
        finally:
            tc.CFG["auth_user"], tc.CFG["auth_password_hash"] = saved
            webguard._auth_ok.clear()

    def test_bind_default_is_not_all_interfaces(self):
        self.assertEqual(tc.validate({})["bind"], "127.0.0.1")
        src = open(web.__file__, encoding="utf-8").read()
        self.assertNotIn('"0.0.0.0"', src)


class ConnectionLimit(unittest.TestCase):
    def test_connections_over_the_cap_are_closed_and_slots_come_back(self):
        slots = threading.BoundedSemaphore(2)
        with patch.object(web.LimitedHTTPServer, "slots", slots):
            servers = [web.LimitedHTTPServer(("127.0.0.1", 0), h) for h in (web.H, web.Redirect)]
            for s in servers:
                threading.Thread(target=s.serve_forever, daemon=True).start()
            try:
                idle = [socket.create_connection(s.server_address, timeout=10) for s in servers]   # one slot each
                deadline = time.time() + 5
                while slots._value and time.time() < deadline:
                    time.sleep(0.01)
                self.assertEqual(slots._value, 0)
                with socket.create_connection(servers[0].server_address, timeout=10) as extra:
                    try:
                        self.assertEqual(extra.recv(1), b"")            # closed without an answer
                    except ConnectionError:
                        pass
                for c in idle:
                    c.close()
                while slots._value < 2 and time.time() < deadline:
                    time.sleep(0.01)
                self.assertEqual(slots._value, 2)
                c = http.client.HTTPConnection(*servers[0].server_address, timeout=10)
                c.request("GET", "/")
                self.assertEqual(c.getresponse().status, 200)
                c.close()
            finally:
                for s in servers:
                    s.shutdown()
                    s.server_close()


class ReaderTest(unittest.TestCase):
    def test_silent_stream_is_killed(self):
        stream, done = MagicMock(), threading.Event()
        with patch.object(web, "STREAM_STALL_S", 0):
            web.stall_guard(stream, [time.monotonic() - 5], done)
        stream.kill.assert_called_once()

    def test_reader_reconnects_after_adb_connect_timeout(self):
        class StopReader(Exception):
            pass

        process = MagicMock()
        process.__enter__.return_value = process
        process.stdout = iter(['{"status":"reconnected"}\n'])
        process.poll.return_value = 0
        timeout = web.subprocess.TimeoutExpired("adb", 30)
        with patch.dict(tc.CFG, demo_state_file=""), patch.object(web, "DEV", "localhost:9"), \
                patch.object(web, "latest", {"line": None, "at": 0}), \
                patch.object(web.subprocess, "run", side_effect=[timeout, None]) as connect, \
                patch.object(web.subprocess, "Popen", return_value=process) as start, \
                patch.object(web.time, "sleep", side_effect=[None, StopReader]):
            with self.assertRaises(StopReader):
                web.reader()
            self.assertEqual(web.latest["line"], '{"status":"reconnected"}')
        self.assertEqual(connect.call_count, 2)
        self.assertEqual(start.call_count, 1)


if __name__ == "__main__":
    unittest.main()
