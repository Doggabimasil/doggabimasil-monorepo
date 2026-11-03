"""Offline tests for the API boundary, with synthetic engines and no credentials."""
from pathlib import Path
import json
import os
import subprocess
import sys
import tempfile
import unittest

WORKER = Path(__file__).with_name("rag_worker.py")


class WorkerTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.env = {**os.environ, "RAG_RUNTIME_DIR": str(self.root),
                    "RAG_ENGINE_FACTORY": "synthetic_engine:factory", "RAG_SITE_ID": "JEONGNEUNG",
                    "RAG_STORY_ID": "test-story", "RAG_CONTENT_VERSION": "synthetic"}
        self.request = {"protocolVersion": 1, "requestId": "test-request", "siteId": "JEONGNEUNG",
                        "storyId": "test-story", "question": "질문", "recentTurns": [],
                        "deadlineAt": "2099-01-01T00:00:00Z"}
        self.module = self.root / "synthetic_engine.py"
        self.module.write_text("""
import json
from pathlib import Path
def write_json(path,value): Path(path).write_text(json.dumps(value))
class Cache:
    directory=Path('.')
    api_calls=1
class Engine:
    def __init__(self):
        self.cache=Cache()
        self.generation_calls=2
        self.capture_rejected_candidate=True
        self.events=[{'usage':{'totalTokenCount':42}}]
    def answer(self,question):
        print('PRIVATE_QUESTION_DIAGNOSTIC_'+question)
        assert not self.capture_rejected_candidate
        write_json(self.cache.directory/'cache.json',{'question':question})
        return {'state':'LOCAL_RESULT_READY','retrieval':{'matches':[{'chunk_id':'chunk'}]},'result':{'status':'ANSWERED','sentences':[
            {'kind':'fact','text':'합성 답변이에요.','citations':[{'chunk_id':'chunk','anchor_id':'anchor'}]}]}}
def factory(): return Engine()
""")

    def call(self):
        result = subprocess.run([sys.executable, str(WORKER)], input=json.dumps(self.request),
                                capture_output=True, text=True, env=self.env, timeout=5)
        self.assertEqual(result.returncode, 0)
        self.assertEqual(result.stderr, "")
        self.assertNotIn("PRIVATE_QUESTION_DIAGNOSTIC", result.stdout)
        return json.loads(result.stdout)

    def test_success_converts_only_ids_and_disables_persistent_query_cache(self):
        r = self.call()
        self.assertIsNone(r["error"])
        self.assertEqual(r["result"]["sentences"][0]["evidence"], [{"chunkId": "chunk", "anchorId": "anchor"}])
        self.assertEqual(r["result"]["retrievedChunkIds"], ["chunk"])
        self.assertEqual(r["usage"], {"generationCalls": 2, "embeddingCalls": 1, "totalTokens": 42})
        self.assertFalse(list(self.root.glob("*.json")))

    def test_legacy_factory_requires_explicit_configuration(self):
        self.env.pop("RAG_ENGINE_FACTORY")
        result = self.call()
        self.assertEqual(result["error"], "AI_PROVIDER_FAILED")
        self.assertIsNone(result["result"])

    def test_context_is_rejected_instead_of_silently_ignored(self):
        self.request["recentTurns"] = [{"answerId": "old", "question": "이전 질문", "answer": "이전 답변"}]
        r = self.call()
        self.assertEqual(r["error"], "AI_CONTEXT_UNAVAILABLE")
        self.assertIsNone(r["result"])

    def test_supported_context_is_forwarded_without_rewriting_original_question(self):
        source = self.module.read_text().replace('def answer(self,question):',
            'def answer(self,question,recent_turns):\n'
            '        assert question == "질문"\n'
            '        assert recent_turns == [{"answerId":"old","question":"이전 질문","answer":"이전 답변"}]')
        self.module.write_text(source)
        self.request["recentTurns"] = [{"answerId":"old","question":"이전 질문","answer":"이전 답변"}]
        result = self.call()
        self.assertIsNone(result["error"])
        self.assertFalse(list(self.root.glob("*.json")))

    def test_other_site_or_unexpected_private_fields_are_not_forwarded(self):
        self.request["siteId"] = "UIREUNG"
        self.assertEqual(self.call()["error"], "AI_PROVIDER_FAILED")
        self.request["siteId"] = "JEONGNEUNG"
        self.request["latitude"] = 37.0
        self.assertEqual(self.call()["error"], "AI_PROVIDER_FAILED")


if __name__ == "__main__":
    unittest.main()
