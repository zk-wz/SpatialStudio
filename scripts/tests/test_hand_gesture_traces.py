"""New capture-only data must never be counted as successful recognition or zero false triggers."""
import json
from pathlib import Path
import runpy
import unittest

summarize = runpy.run_path(str(Path(__file__).resolve().parents[1] / 'analyze-hand-gesture-traces.py'))['summarize']


class HandGestureTraceSummaryTest(unittest.TestCase):
    def capture(self, mode='GUIDED', complete=True):
        rows = [dict(kind='header', schema=17, batch='test', round=1, hand='RIGHT',
                     protocol='right-fist-open-continuous-v1', mode=mode, expected='DOWN', target_model_available=False),
                dict(kind='raw', hand='RIGHT', t_ns=0, sample_ns=100, palm_valid=True,
                     joints=[dict(index=str(i), position=[0, 0, 0]) for i in range(26)]),
                dict(kind='cue', t_ns=2_000_000_000),
                dict(kind='end', t_ns=5_000_000_000, complete=complete, reason='timed_complete')]
        return '\n'.join(json.dumps(row) for row in rows).encode()

    def test_complete_guided_collection_is_not_a_missed_gesture(self):
        r = summarize('round.jsonl', self.capture())
        self.assertTrue(r['complete'])
        self.assertIsNone(r['exact_action_result'])
        self.assertEqual([26, 26], r['joint_count_range'])
        self.assertEqual(3000, r['action_duration_ms'])
        self.assertEqual('captured; awaiting model', r['observation'])

    def test_normal_use_without_a_model_is_not_zero_false_triggers(self):
        r = summarize('round.jsonl', self.capture('NO_INTENT'))
        self.assertIsNone(r['false_trigger_count'])
        self.assertIsNone(r['no_intent_result'])

    def test_available_model_with_disabled_switch_has_no_online_score(self):
        data=self.capture().decode().splitlines()
        header=json.loads(data[0]);header.update(target_model_available=True,enabled=False)
        data[0]=json.dumps(header)
        r=summarize('round.jsonl','\n'.join(data).encode())
        self.assertIsNone(r['exact_action_result'])
        self.assertFalse(r['recognition_enabled'])

    def test_no_intent_pause_keeps_observed_events_but_is_not_a_zero_false_trigger_result(self):
        rows = [json.loads(line) for line in self.capture('NO_INTENT').splitlines()]
        rows[0].update(target_model_available=True, recognition_enabled=True)
        rows.insert(-1, dict(kind='frame', hand='RIGHT', recognition_enabled=False))
        data = lambda: '\n'.join(json.dumps(row) for row in rows).encode()
        r = summarize('round.jsonl', data())
        self.assertEqual('captured; recognition coverage partial', r['observation'])
        self.assertEqual(1, r['recognition_paused_frames'])
        self.assertIsNone(r['false_trigger_count'])
        self.assertIsNone(r['no_intent_result'])

        rows.insert(-1, dict(kind='gesture', hand='RIGHT', direction='RIGHT'))
        r = summarize('round.jsonl', data())
        self.assertEqual(1, r['false_trigger_count'])
        self.assertFalse(r['no_intent_result'])

    def test_partial_or_malformed_recording_stays_incomplete(self):
        self.assertFalse(summarize('round.jsonl.partial', self.capture())['complete'])
        self.assertFalse(summarize('round.jsonl', self.capture() + b'\nmalformed')['complete'])
        self.assertFalse(summarize('round.jsonl', self.capture(complete=False))['complete'])

    def test_recording_recognition_is_scored_with_navigation_disabled(self):
        rows = [json.loads(line) for line in self.capture().splitlines()]
        rows[0].update(schema=18, target_model_available=True, enabled=False, recognition_enabled=True)
        rows.insert(-1, dict(kind='gesture', hand='RIGHT', direction='DOWN', t_ns=3_000_000_000))
        report = summarize('round.jsonl', '\n'.join(json.dumps(row) for row in rows).encode())
        self.assertTrue(report['exact_action_result'])
        self.assertTrue(report['recognition_enabled'])
        self.assertFalse(report['shortcuts_enabled'])


if __name__ == '__main__':
    unittest.main()
