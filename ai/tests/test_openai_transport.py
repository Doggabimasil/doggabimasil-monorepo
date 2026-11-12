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

    def test_generation_and_embedding_share_openai_tls_without_gemini_credential(self):
        embedding = {'model': p.EMBED_MODEL, 'data': [{'index': 0, 'embedding': [0.1]*768}],
                     'usage': {'total_tokens': 3}}
        Connection.responses=[Response(body=json.dumps(completed()).encode()),
                              Response(body=json.dumps(embedding).encode()),
                              Response(body=json.dumps(completed()).encode())]
        self.call()
        p.post(p.EMBED_MODEL, 'embedContent', {'content': {'parts': [{'text': 'query'}]}}, None)
        self.call()
        self.assertEqual([c.args[0] for c in Connection.instances], ['api.openai.com'])
        requests = Connection.instances[0].requests
        self.assertEqual([args[1] for args, _ in requests], ['/v1/responses', '/v1/embeddings', '/v1/responses'])
        body = json.loads(requests[1][1]['body'])
        self.assertEqual((body['model'], body['dimensions'], body['input']), (p.EMBED_MODEL, 768, 'query'))
        for _, kw in requests:
            self.assertEqual(kw['headers']['Authorization'], 'Bearer '+KEY)
            self.assertNotIn('x-goog-api-key', kw['headers'])
        self.assertEqual([x['connectionReused'] for x in p.usage_snapshot()['providerCalls']], [False,True,True])
        self.assertEqual(p.usage_snapshot()['totalTokens'], 21)

    def test_embedding_rejects_wrong_model_dimensions_and_duplicate_results(self):
        valid = {'model': p.EMBED_MODEL, 'data': [{'index': 0, 'embedding': [0.1]*768}]}
        self.assertEqual(len(o.normalize_embedding(valid)['embedding']['values']), 768)
        for invalid in ({**valid, 'model': 'gemini-embedding-2'},
                        {**valid, 'data': [{'index': 0, 'embedding': [1.0]*767}]},
                        {**valid, 'data': valid['data']*2}):
            with self.assertRaises(ValueError): o.normalize_embedding(invalid)

    def test_planning_is_bounded_and_answer_keeps_remaining_budget(self):
        with patch.object(p, '_attempt', return_value=({'status': 'response_received'}, {})) as attempt:
            self.call()
            planning_budget = attempt.call_args.kwargs['timeout_seconds']
            self.call()
            answer_budget = attempt.call_args.kwargs['timeout_seconds']
        self.assertGreater(planning_budget, 0)
        self.assertLessEqual(planning_budget, 5)
        self.assertGreater(answer_budget, 5)
        self.assertLessEqual(answer_budget, 15)

    def test_default_fallback_needs_no_gemini_credential(self):
        with patch.dict(os.environ):
            for name in ('RAG_GENERATION_FALLBACK', 'GEMINI_API_KEY', 'GEMINI_API_KEY_FILE'):
                os.environ.pop(name, None)
            self.assertIsNone(p.fallback_provider())
            self.assertEqual(p.load_key(), KEY)

    def test_only_complete_json_is_adapted_truncation_and_refusal_are_failures(self):
        self.assertEqual(o.normalize(completed())['usageMetadata']['totalTokenCount'],9)
        for change in [{'status':'incomplete'}, {'output':[]}, {'output':[{'type':'message','status':'completed','content':[{'type':'refusal','refusal':'no'}]}]}]:
            with self.assertRaises(ValueError):o.normalize({**completed(),**change})

    def test_explicit_final_is_selected_without_exposing_commentary_or_extra_calls(self):
        final = {**completed()['output'][0], 'role': 'assistant', 'phase': 'final_answer'}
        commentary = {**final, 'phase': 'commentary',
                      'content': [{'type': 'output_text', 'text': 'PRIVATE INTERMEDIATE TEXT'}]}
        response = {**completed(), 'output': [commentary, final]}
        value = o.normalize(response)
        self.assertEqual(value['candidates'][0]['content']['parts'][0]['text'], '{"a":"ok"}')
        self.assertNotIn('PRIVATE', json.dumps(value))
        self.assertEqual(value['usageMetadata']['totalTokenCount'], 9)
        self.assertEqual(Connection.instances, [])

    def test_missing_duplicate_untagged_or_incomplete_finals_are_rejected(self):
        final = {**completed()['output'][0], 'phase': 'final_answer'}
        for messages in ([{**final, 'phase': 'commentary'}], [final, final],
                         [completed()['output'][0], final], [{**final, 'status': 'incomplete'}],
                         [{**final, 'phase': 'unknown'}]):
            with self.subTest(messages=messages), self.assertRaises(ValueError):
                o.normalize({**completed(), 'output': messages})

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

    def test_planning_budget_leaves_time_for_embedding_and_answer(self):
        with patch.object(p, '_attempt', return_value=({}, {})) as attempt:
            self.call()
        budget = attempt.call_args.kwargs['timeout_seconds']
        self.assertGreater(budget, 0)
        self.assertLessEqual(budget, 5)
        self.assertEqual(attempt.call_args.kwargs['stage'], 'planning')

    def test_default_is_openai_without_implicit_gemini_fallback_and_unknown_provider_fails_closed(self):
        os.environ.pop('RAG_GENERATION_PROVIDER'); os.environ.pop('RAG_GENERATION_FALLBACK')
        self.assertEqual(p.generation_order(),['openai'])
        os.environ['RAG_GENERATION_PROVIDER']='gemini'; self.assertEqual(p.generation_order(),['gemini'])
        os.environ['RAG_GENERATION_PROVIDER']='unsupported'
        with self.assertRaises(ValueError):self.call()

if __name__=='__main__':unittest.main()
