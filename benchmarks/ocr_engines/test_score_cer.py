import unittest

from score_cer import evaluate, edit_distance, normalize


class ScoreCerTest(unittest.TestCase):
    def test_edit_distance(self):
        self.assertEqual(edit_distance("東京", "東亰"), 1)

    def test_whitespace_is_ignored(self):
        self.assertEqual(normalize(" あ い\nう "), "あいう")

    def test_missing_image_counts_as_full_deletion(self):
        report = evaluate(
            [{"image": "one.png", "lines": ["東京"]}],
            [],
        )
        self.assertEqual(report["matched"], 0)
        self.assertEqual(report["coverage"], 0.0)
        self.assertEqual(report["cer"], 1.0)

    def test_failed_image_counts_as_full_deletion(self):
        report = evaluate(
            [{"image": "one.png", "lines": ["東京"]}],
            [{"image": "/tmp/one.png", "error": "inference failed", "lines": []}],
        )
        self.assertEqual(report["matched"], 0)
        self.assertEqual(report["cer"], 1.0)

    def test_exact_match_and_path_basename(self):
        report = evaluate(
            [{"image": "fixtures/one.png", "lines": ["東京", "駅"]}],
            [{"image": "/runner/work/fixtures/one.png", "lines": [
                {"text": "東京"}, {"text": "駅"}
            ]}],
        )
        self.assertEqual(report["matched"], 1)
        self.assertEqual(report["exact_matches"], 1)
        self.assertEqual(report["cer"], 0.0)

    def test_duplicate_result_basenames_are_rejected(self):
        with self.assertRaises(ValueError):
            evaluate(
                [{"image": "one.png", "lines": ["東京"]}],
                [
                    {"image": "/a/one.png", "lines": []},
                    {"image": "/b/one.png", "lines": []},
                ],
            )


if __name__ == "__main__":
    unittest.main()
