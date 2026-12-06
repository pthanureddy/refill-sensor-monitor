import unittest

from tools.inspect_capture import inspect


class CaptureTests(unittest.TestCase):
    def test_clean_transitions_and_last_reading(self):
        result = inspect(["LEVEL,1,1,220,normal,512\r\n", "", "LEVEL,1,2,860,refill,341\n"])
        self.assertEqual(result["issues"], [])
        self.assertEqual(result["events"], 2)
        self.assertEqual(result["state_counts"], {"normal": 1, "refill": 1})
        self.assertEqual(result["last"], {"sequence": 2, "uptime_ms": 860, "state": "refill", "adc": 341})

    def test_missing_and_out_of_order_records_do_not_replace_latest(self):
        result = inspect(["LEVEL,1,15,500,normal,510", "LEVEL,1,18,1400,open,1023",
                          "LEVEL,1,17,900,short,0", "LEVEL,1,18,1400,open,1023"])
        self.assertEqual(result["missing_events"], 2)
        self.assertEqual(result["events"], 2)
        self.assertEqual(result["last"]["sequence"], 18)
        self.assertEqual([issue["line"] for issue in result["issues"]], [2, 3, 4])

    def test_counter_rollover_and_mid_session_start(self):
        result = inspect(["LEVEL,1,4294967295,4294967290,refill,335", "LEVEL,1,0,250,normal,501"])
        self.assertEqual(result["issues"], [])
        self.assertEqual(result["missing_events"], 0)

    def test_rejects_malformed_fields_without_counting_them(self):
        for record in ("LEVEL,2,1,220,normal,512", "LEVEL,1,1,220,other,512", "LEVEL,1,1,220,short,1024",
                       "LEVEL,1,1,-1,normal,512", "LEVEL,1,x,220,normal,512", "truncated"):
            with self.subTest(record=record):
                result = inspect([record, "LEVEL,1,5,900,invalid,730"])
                self.assertEqual(result["events"], 1)
                self.assertEqual(result["issues"][0]["line"], 1)

    def test_empty_capture(self):
        self.assertEqual(inspect(["\n"])["issues"], [{"reason": "no valid records"}])

    def test_impossible_reading_and_consecutive_duplicate_states(self):
        result = inspect(["LEVEL,1,1,220,normal,512", "LEVEL,1,2,620,refill,1023",
                          "LEVEL,1,2,620,normal,513", "LEVEL,1,3,920,normal,505"])
        self.assertEqual(result["events"], 2)
        self.assertEqual(result["missing_events"], 1)
        self.assertIn("indicates open", result["issues"][0]["reason"])
        self.assertIn("repeat the same state", result["issues"][1]["reason"])


if __name__ == "__main__":
    unittest.main()
