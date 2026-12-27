import json, os, subprocess, sys, tempfile, unittest
import xml.etree.ElementTree as ET

from tests import CONVERTER, SAMPLES, SAMPLE_LOG, expect

NS = {"t": "http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"}


class Wolf2Tcx(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.exp = expect()
        cls.out = tempfile.mkdtemp(prefix="w2t-")
        r = subprocess.run([sys.executable, "-I", CONVERTER, os.path.join(SAMPLES, SAMPLE_LOG), "-o", cls.out,
                            "--tz", "UTC"], capture_output=True, text=True)
        assert r.returncode == 0, r.stdout + r.stderr
        cls.tcx = [f for f in os.listdir(cls.out) if f.endswith(".tcx")]

    def test_one_workout(self):
        self.assertEqual(len(self.tcx), 1)
        self.assertRegex(self.tcx[0], r"^\d{4}-\d\d-\d\d_\d{4}_treadmill\.tcx$")

    def test_tcx_valid_and_matches(self):
        root = ET.parse(os.path.join(self.out, self.tcx[0])).getroot()
        lap = root.find(".//t:Lap", NS)
        dist = float(lap.find("t:DistanceMeters", NS).text)
        self.assertAlmostEqual(dist, int(self.exp["distance_m"]), delta=1.5)
        secs = int(lap.find("t:TotalTimeSeconds", NS).text)
        self.assertLessEqual(abs(secs - int(self.exp["run_sec"])), 1)
        self.assertEqual(int(lap.find("t:MaximumHeartRateBpm/t:Value", NS).text), int(self.exp["hr_max"]))
        pts = root.findall(".//t:Trackpoint", NS)
        self.assertGreater(len(pts), int(self.exp["run_sec"]) - 5)

    def test_summary_and_detail(self):
        base = os.path.join(self.out, self.tcx[0][:-4])
        s = json.load(open(base + ".json", encoding="utf-8"))
        d = json.load(open(base + ".detail.json", encoding="utf-8"))
        self.assertEqual(s["file"], self.tcx[0])
        self.assertEqual(s["pauses"], int(self.exp["pauses"]))
        self.assertGreater(s["kcal"], 0)
        full = [x for x in d["splits"] if not x.get("partial")]
        self.assertEqual(len(full), int(self.exp["splits"]))
        self.assertIn("1k", d["best"])
        self.assertIn("5k", d["best"])

    def test_weight_override_only_when_log_has_none(self):
        out = tempfile.mkdtemp(prefix="w2t-")
        subprocess.run([sys.executable, "-I", CONVERTER, os.path.join(SAMPLES, SAMPLE_LOG), "-o", out, "--tz", "UTC",
                        "--weight-kg", "120"], check=True, capture_output=True)
        a = json.load(open(os.path.join(self.out, self.tcx[0][:-4] + ".json"), encoding="utf-8"))
        b = json.load(open(os.path.join(out, self.tcx[0][:-4] + ".json"), encoding="utf-8"))
        self.assertEqual(a["kcal"], b["kcal"])       # the log has a weight line, so the fallback is not used


if __name__ == "__main__":
    unittest.main()
