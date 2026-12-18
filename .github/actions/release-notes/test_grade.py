import argparse
import unittest
from unittest import mock

import cleanup
import grade

FACTS = {"release": "v1.40.0", "pull_requests": [], "public_api_removals": [], "default_value_changes": []}


def pr(number, labels=(), login="alice"):
    return {"number": number, "labels": list(labels), "author": {"login": login}}


def notes(**overrides):
    base = {
        "highlights": ["Joins are more reliable."],
        "upgrade_notes": [{"type": "new_default", "change": "Timeout is 10s, was 5s.",
                           "what_to_do": "If you rely on 5s, set it.", "prs": [1]}],
        "items": [
            {"section": "bug_fixes", "group": None, "text": "Joins retry on 5xx.", "prs": [2]},
            {"section": "internal", "group": None, "text": "CI update", "prs": [3]},
        ],
    }
    base.update(overrides)
    return base


def judged(upgrade=25, scan=15, spec=10, changes=(), findings=()):
    return {"behavior_changes": list(changes), "upgrade_safety": upgrade, "scannability": scan,
            "specificity": spec, "findings": list(findings)}


PRS = [pr(1, ["pr:improvement"]), pr(2, ["pr:bug"]), pr(3, ["pr:ci"])]


def run_grade(n=None, judge_answer=None, unknown=()):
    with mock.patch.object(grade, "unknown_api_names", return_value=list(unknown)):
        return grade.grade(n or notes(), "## Highlights\n\nJoins are more reliable.\n", FACTS, PRS, "v1.40.0",
                           lambda messages: judge_answer or judged())


class ColorTest(unittest.TestCase):
    def test_thresholds(self):
        self.assertEqual(grade.color(85), "green")
        self.assertEqual(grade.color(84), "yellow")
        self.assertEqual(grade.color(60), "yellow")
        self.assertEqual(grade.color(59), "red")

    def test_custom_thresholds(self):
        self.assertEqual(grade.color(80, green=80, yellow=50), "green")
        self.assertEqual(grade.color(49, green=80, yellow=50), "red")


class GradeTest(unittest.TestCase):
    def test_clean_notes_are_green(self):
        report = run_grade()
        self.assertEqual(report["score"], 100)
        self.assertEqual(report["color"], "green")

    def test_an_undisclosed_behavior_change_caps_the_score(self):
        change = {"pr": 2, "change": "Timed-out rings end as TimeoutNoAnswer.", "disclosed": False}
        report = run_grade(judge_answer=judged(changes=[change]))
        self.assertEqual(report["raw"], 100)
        self.assertEqual(report["score"], grade.GATE_CAP)
        self.assertEqual(report["color"], "red")

    def test_an_unknown_api_name_caps_the_score(self):
        report = run_grade(unknown=["Call.joinNow"])
        self.assertEqual(report["score"], grade.GATE_CAP)

    def test_a_failed_gate_stays_red_with_lowered_thresholds(self):
        with mock.patch.object(grade, "unknown_api_names", return_value=["Ghost"]):
            report = grade.grade(notes(), "## Highlights\n", FACTS, PRS, "v1.40.0",
                                 lambda messages: judged(), green=50, yellow=40)
        self.assertEqual(report["score"], 39)
        self.assertEqual(report["color"], "red")

    def test_judged_points_are_clamped(self):
        report = run_grade(judge_answer=judged(upgrade=40, scan=-3))
        self.assertEqual(report["judged"], {"upgrade_safety": 25, "scannability": 0, "specificity": 10})

    def test_an_internal_pr_in_a_public_section_is_misplaced(self):
        moved = notes(items=[
            {"section": "bug_fixes", "group": None, "text": "Joins retry.", "prs": [2]},
            {"section": "bug_fixes", "group": None, "text": "CI update.", "prs": [3]},
        ])
        report = run_grade(moved)
        self.assertEqual(report["measured"]["classification"]["misplaced"], [3])

    def test_long_entries_cost_brevity(self):
        long = notes(items=[{"section": "bug_fixes", "group": None, "text": "word " * 40, "prs": [2]},
                            {"section": "internal", "group": None, "text": "CI", "prs": [3]}])
        self.assertEqual(run_grade(long)["measured"]["brevity"]["score"], 14)

    def test_feedback_names_the_problems(self):
        change = {"pr": 2, "change": "Rings end as TimeoutNoAnswer.", "disclosed": False}
        report = run_grade(judge_answer=judged(changes=[change], findings=["Order the table by risk."]),
                           unknown=["Foo"])
        text = grade.feedback(report)
        for expected in ("#2", "`Foo`", "Order the table by risk.", "red"):
            self.assertIn(expected, text)
        self.assertIn("#2 not disclosed", grade.one_line(report))

    def test_feedback_names_measured_deductions(self):
        moved = notes(items=[
            {"section": "bug_fixes", "group": None, "text": "word " * 40, "prs": [2]},
            {"section": "bug_fixes", "group": None, "text": "CI update.", "prs": [3]},
        ])
        text = grade.feedback(run_grade(moved))
        self.assertIn("Entries over 35 words: 1", text)
        self.assertIn("Wrong section for #3", text)

    def test_clean_notes_get_no_measured_feedback(self):
        self.assertEqual(grade.measured_feedback(run_grade()["measured"]), [])

    def test_report_shows_the_cap(self):
        report = run_grade(unknown=["Foo"])
        self.assertIn("capped from 100", grade.report_markdown(report))

    def test_unknown_api_names_skip_words_and_packages(self):
        rendered = "Use `Call.join`, `org.jni_zero`, `local`, `Ghost` and `URL`."
        seen = []

        def fake_run(cmd, capture_output):
            seen.append(cmd[5])
            return mock.Mock(returncode=1 if cmd[5] == "Ghost" else 0)

        with mock.patch.object(grade.subprocess, "run", side_effect=fake_run):
            self.assertEqual(grade.unknown_api_names(rendered, "v1.40.0"), ["Ghost"])
        self.assertEqual(sorted(seen), ["Ghost", "join"])


class RetryTest(unittest.TestCase):
    def args(self):
        return argparse.Namespace(repo="GetStream/x", tag="v1.40.0", green=85, yellow=60)

    def loop(self, judge_answers, rewrite):
        answers = iter(judge_answers)
        with mock.patch.object(grade, "unknown_api_names", return_value=[]):
            return cleanup.grade_and_retry(
                notes(), FACTS, PRS, ["alice"], self.args(), "v1.39.0", False, [1, 2, 3],
                lambda messages: rewrite, lambda messages: next(answers), None)

    def test_green_notes_are_not_rewritten(self):
        kept, report = self.loop([judged()], rewrite=None)
        self.assertEqual(kept, notes())
        self.assertEqual(report["color"], "green")

    def test_a_better_rewrite_replaces_the_first_notes(self):
        better = notes(highlights=["Joins and rings are more reliable."])
        kept, report = self.loop([judged(upgrade=5), judged()], rewrite=better)
        self.assertEqual(kept, better)
        self.assertEqual(report["color"], "green")

    def test_a_worse_rewrite_keeps_the_first_notes(self):
        worse = notes(highlights=["Changes."])
        kept, report = self.loop([judged(upgrade=15), judged(upgrade=5)], rewrite=worse)
        self.assertEqual(kept, notes())
        self.assertEqual(report["judged"]["upgrade_safety"], 15)

    def test_a_rewrite_that_fails_validation_keeps_the_first_notes(self):
        invalid = notes(items=[])
        kept, report = self.loop([judged(upgrade=5)], rewrite=invalid)
        self.assertEqual(kept, notes())


if __name__ == "__main__":
    unittest.main()
