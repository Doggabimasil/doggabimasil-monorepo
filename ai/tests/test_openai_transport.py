"""Opt-in generation transport retains grounding, call caps and deadline semantics."""
import json
import os
import time
import unittest
from unittest.mock import patch
from doggabi_rag import provider as p, _openai as o
from test_provider_transport import Connection, Response

KEY = 'sk-SYNTHETIC0000000000000000000000000000'
GEMINI = 'AIzaSYNTHETICTEST000000000000'
PAYLOAD = {'systemInstruction': {'parts': [{'text': 'preserved instructions'}]},
           'contents': [{'role': 'user', 'parts': [{'text': 'preserved evidence'}]}],
           'generationConfig': {'maxOutputTokens': 3000, 'responseJsonSchema': {
               'type': 'object', 'properties': {'a': {'type': 'string'}},
               'required': ['a'], 'additionalProperties': False}}}

def completed():
    return {'status': 'completed', 'output': [{'type': 'message', 'status': 'completed',
             'content': [{'type': 'output_text', 'text': '{"a":"ok"}'}]}],
            'usage': {'total_tokens': 9}}

class OpenAiTransportTests(unittest.TestCase):
    def setUp(self):
        self.env = patch.dict(os.environ, {'RAG_GENERATION_PROVIDER': 'openai', 'RAG_GENERATION_FALLBACK': 'none', 'OPENAI_API_KEY': KEY})
        self.env.start(); self.addCleanup(self.env.stop)
        self.file_env = patch.dict(os.environ)
        self.file_env.start(); os.environ.pop('OPENAI_API_KEY_FILE', None); self.addCleanup(self.file_env.stop)
        Connection.responses=[]; Connection.instances=[]
        self.transport=patch.object(p.http.client,'HTTPSConnection',Connection)
        self.transport.start(); self.addCleanup(self.transport.stop)
        p.set_deadline(time.monotonic()+15)
        self.addCleanup(o.reset); self.addCleanup(p._close_connection)

    def call(self):
        return p.post(p.ANSWER_MODEL, 'generateContent', PAYLOAD, GEMINI)

    def test_wire_conversion_preserves_instruction_evidence_schema_and_disables_storage_reasoning(self):
        data=json.loads(o.request_body(PAYLOAD))
        self.assertEqual(data['instructions'],'preserved instructions')
        self.assertEqual(data['input'][0]['content'],'preserved evidence')
        self.assertEqual(data['text']['format']['schema'],PAYLOAD['generationConfig']['responseJsonSchema'])
        self.assertFalse(data['store']); self.assertFalse(data['stream'])
        self.assertEqual(data['reasoning'],{'effort':'none'})
        self.assertEqual(data['service_tier'],'default')

    def test_sol_low_reasoning_is_opt_in_and_omits_sampling_override(self):
        with patch.dict(os.environ, {'RAG_OPENAI_MODEL': 'gpt-6-sol', 'RAG_OPENAI_REASONING': 'low'}):
            value = json.loads(o.request_body(PAYLOAD))
            self.assertEqual(value['reasoning'], {'effort': 'low'})
            self.assertNotIn('temperature', value)
        for settings in ({'RAG_OPENAI_MODEL': 'gpt-6-luna', 'RAG_OPENAI_REASONING': 'low'},
                         {'RAG_OPENAI_REASONING': 'unbounded'}):
            with patch.dict(os.environ, settings), self.assertRaises(ValueError):o.request_body(PAYLOAD)

    def test_generation_google_embedding_generation_keep_separate_origins_credentials_and_tls(self):
        Connection.responses=[Response(body=json.dumps(completed()).encode()),Response(),
                              Response(body=json.dumps(completed()).encode())]
        self.call()
        p.post(p.EMBED_MODEL,'embedContent',{},GEMINI)
        self.call()
        self.assertEqual([c.args[0] for c in Connection.instances],['api.openai.com','generativelanguage.googleapis.com'])
        self.assertEqual(len(Connection.instances[0].requests),2)
        for args, kw in Connection.instances[0].requests:
            self.assertEqual(kw['headers']['Authorization'],'Bearer '+KEY)
            self.assertNotIn('x-goog-api-key',kw['headers'])
        headers=Connection.instances[1].requests[0][1]['headers']
        self.assertEqual(headers['x-goog-api-key'],GEMINI); self.assertNotIn('Authorization',headers)
        self.assertEqual(p.usage_snapshot()['generationCalls'],2)
        self.assertEqual(p.usage_snapshot()['embeddingCalls'],1)
        self.assertEqual([x['connectionReused'] for x in p.usage_snapshot()['providerCalls']],[False,False,True])
        p.set_deadline(time.monotonic()+15)
        self.assertTrue(all(c.closed for c in Connection.instances))

    def test_only_complete_json_is_adapted_truncation_and_refusal_are_failures(self):
        self.assertEqual(o.normalize(completed())['usageMetadata']['totalTokenCount'],9)
        for change in [{'status':'incomplete'}, {'output':[]}, {'output':[{'type':'message','status':'completed','content':[{'type':'refusal','refusal':'no'}]}]}]:
            with self.assertRaises(ValueError):o.normalize({**completed(),**change})

    def test_provider_failure_is_not_retried_and_cannot_leak_error_body(self):
        Connection.responses=[Response(503,('private '+KEY).encode())]
        meta,result=self.call()
        self.assertIsNone(result); self.assertEqual(p.provider_error(),'AI_PROVIDER_UNAVAILABLE')
        self.assertEqual(len(Connection.instances[0].requests),1)
        self.assertNotIn(KEY,json.dumps(meta)+json.dumps(p.usage_snapshot()))

    def test_same_call_cap_and_deadline_apply_to_openai(self):
        Connection.responses=[Response(body=json.dumps(completed()).encode()) for _ in range(2)]
        self.call(); self.call()
        with self.assertRaises(RuntimeError):self.call()
        p._deadline=time.monotonic()-1
        with self.assertRaises(TimeoutError):p.post(p.EMBED_MODEL,'embedContent',{},GEMINI)
        self.assertEqual(len(Connection.instances[0].requests),2)

    def test_missing_key_never_falls_back_or_sends_a_request(self):
        os.environ.pop('OPENAI_API_KEY')
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(Connection.instances,[])

    def test_default_is_openai_with_gemini_fallback_and_unknown_provider_fails_closed(self):
        os.environ.pop('RAG_GENERATION_PROVIDER'); os.environ.pop('RAG_GENERATION_FALLBACK')
        self.assertEqual(p.generation_order(),['openai','gemini'])
        os.environ['RAG_GENERATION_PROVIDER']='gemini'; self.assertEqual(p.generation_order(),['gemini'])
        os.environ['RAG_GENERATION_PROVIDER']='unsupported'
        with self.assertRaises(ValueError):self.call()

if __name__=='__main__':unittest.main()
