import unittest

import tests  # noqa: F401  (sets TREADDASH_CONFIG before the bridge modules load)
import treaddash_config as tc


class Config(unittest.TestCase):
    def ok(self, **kw):
        return tc.validate(kw)

    def bad(self, **kw):
        with self.assertRaises(tc.ConfigError):
            tc.validate(kw)

    def test_defaults_are_local_only(self):
        c = self.ok()
        self.assertEqual(c["bind"], "127.0.0.1")
        self.assertFalse(c["allow_plain_http"])
        self.assertEqual(c["allowed_networks"], ["private"])
        self.assertEqual(c["default_user"], "runner1")

    def test_values_reaching_adb_are_validated(self):
        self.bad(treadmill="192.0.2.5; reboot")
        self.bad(treadmill="$(id)")
        self.bad(treadmill="host name")
        self.bad(dash_package="io.github.x;rm")
        self.bad(dash_package="x")
        self.bad(ifit_activity="com.x/.A b")
        self.assertEqual(self.ok(treadmill="192.0.2.5")["adb_serial"], "192.0.2.5:5555")
        self.assertEqual(self.ok(treadmill="console.lan:5556")["adb_serial"], "console.lan:5556")

    def test_people_domain_and_paths(self):
        self.bad(users=[])
        self.bad(users=["Bad Name"])
        self.bad(users=["<script>"])
        self.bad(users=["runner1"], default_user="other")
        self.bad(domain="evil.example/x")
        self.bad(domain="a b")
        self.bad(data_dir="relative/path")
        self.bad(bind="not-an-ip")
        self.bad(allowed_networks=["300.1.2.3/8"])
        self.bad(tz="Europe/Berlin; x")
        self.bad(weight_kg=5)
        self.bad(nonsense=1)
        self.assertEqual(self.ok(domain="dash.example.com", https_port=8443)["origin"], "https://dash.example.com:8443")

    def test_http_origin_only_for_the_loopback_demo(self):
        demo = dict(demo_state_file="state.json", allow_plain_http=True, http_port=18765,
                    tls_cert="/nonexistent/cert.pem", tls_key="/nonexistent/key.pem")
        self.assertEqual(self.ok(**demo)["origin"], "http://127.0.0.1:18765")
        self.assertEqual(self.ok(**dict(demo, bind="::1"))["origin"], "http://[::1]:18765")
        for change in (dict(bind="192.0.2.10"), dict(demo_state_file=""), dict(allow_plain_http=False)):
            self.assertEqual(self.ok(**dict(demo, **change))["origin"], "https://localhost")

    def test_auth_needs_a_hash(self):
        self.bad(auth_user="me")
        self.bad(auth_user="me", auth_password_hash="plaintext")
        h = tc.hash_password("correct horse battery", iterations=10000)
        self.ok(auth_user="me", auth_password_hash=h)
        self.assertTrue(tc.check_password("correct horse battery", h))
        self.assertFalse(tc.check_password("wrong", h))

    def test_wolf2tcx_args(self):
        c = self.ok(tz="Europe/Berlin", weight_kg=70)
        self.assertEqual(tc.wolf2tcx_args(c), ["--tz", "Europe/Berlin", "--weight-kg", "70"])


if __name__ == "__main__":
    unittest.main()
