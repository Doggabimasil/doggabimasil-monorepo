"""One replacement on a different provider, only for capacity failures, under the original deadline."""
import json
import os
import time
import unittest
from unittest.mock import patch
from doggabi_rag import provider as p, _openai as o
from test_provider_transport import Connection, Response
from test_openai_transport import PAYLOAD, KEY, GEMINI, completed

GOOGLE = json.dumps({'candidates':[{'finishReason':'STOP','content':{'parts':[{'text':'{"a":"ok"}'}]}}],
                     'usageMetadata':{'totalTokenCount':7}}).encode()
OPENAI = json.dumps(completed()).encode()
OPENAI_HOST, GOOGLE_HOST = 'api.openai.com', 'generativelanguage.googleapis.com'

class FailoverTests(unittest.TestCase):
    def setUp(self):
        self.env=patch.dict(os.environ,{'RAG_GENERATION_PROVIDER':'openai','OPENAI_API_KEY':KEY,
                                       'RAG_GENERATION_FALLBACK':'gemini'})
        self.env.start();self.addCleanup(self.env.stop)
        for key in ('OPENAI_API_KEY_FILE','RAG_GENERATION_ORDER','RAG_EXPERIMENTAL_FAILOVER'):os.environ.pop(key,None)
        Connection.responses=[];Connection.instances=[]
        self.net=patch.object(p.http.client,'HTTPSConnection',Connection)
        self.net.start();self.addCleanup(self.net.stop)
        self.addCleanup(o.reset);self.addCleanup(p._close_connection)
        p.set_deadline(time.monotonic()+15)

    def call(self):return p.post(p.ANSWER_MODEL,'generateContent',PAYLOAD,GEMINI)
    def hosts(self):return [c.args[0] for c in Connection.instances]
    def reset(self,*responses):
        p.set_deadline(time.monotonic()+15);Connection.responses=list(responses);Connection.instances=[]

    def test_slow_primary_is_closed_then_replaced_once_under_same_deadline(self):
        Connection.responses=[TimeoutError(),Response(body=GOOGLE)]
        deadline=p._deadline
        meta,result=self.call()
        self.assertIsNotNone(result);self.assertEqual(p._deadline,deadline)
        self.assertTrue(Connection.instances[0].closed)
        self.assertEqual(self.hosts(),[OPENAI_HOST,GOOGLE_HOST])
        self.assertEqual(p.usage_snapshot()['generationCalls'],2)
        calls=p.usage_snapshot()['providerCalls']
        self.assertEqual([x['outcome'] for x in calls],['timeout','response_received'])
        self.assertEqual([x['provider'] for x in calls],['openai','gemini'])

    def test_every_capacity_failure_moves_once_to_the_other_provider(self):
        for failure in [Response(503,b'private'),Response(429,b'private'),Response(500,b'private'),ConnectionResetError()]:
            self.reset(failure,Response(body=GOOGLE))
            meta,result=self.call()
            self.assertIsNotNone(result,failure)
            self.assertEqual(self.hosts(),[OPENAI_HOST,GOOGLE_HOST])

    def test_two_generation_stages_allow_four_actual_attempts_and_only_one_embedding(self):
        Connection.responses=[Response(503,b'private provider error'),Response(body=GOOGLE),Response(body=json.dumps({'model': p.EMBED_MODEL, 'data':[{'index':0,'embedding':[0.1]*768}]}).encode()),
                              TimeoutError(),Response(body=GOOGLE)]
        self.call();p.post(p.EMBED_MODEL,'embedContent',{'content':{'parts':[{'text':'query'}]}},None);self.call()
        usage=p.usage_snapshot()
        self.assertEqual((usage['generationCalls'],usage['embeddingCalls']),(4,1))
        self.assertEqual([e['stage'] for e in usage['providerCalls']],['planning','planning','embedding','answer','answer'])
        with self.assertRaises(RuntimeError):self.call()
        with self.assertRaises(RuntimeError):p.post(p.EMBED_MODEL,'embedContent',{'content':{'parts':[{'text':'query'}]}},None)
        self.assertEqual(sum(len(c.requests) for c in Connection.instances),5)

    def test_credential_and_invalid_output_are_never_replaced(self):
        for response in [Response(401,b'private'),Response(403,b'private'),Response(body=b'{}')]:
            self.reset(response)
            meta,result=self.call()
            self.assertIsNone(result)
            self.assertEqual(p.usage_snapshot()['generationCalls'],1)
            self.assertEqual(len(Connection.instances[0].requests),1)

    def test_replacement_failure_is_not_retried_or_misclassified_as_the_previous_503(self):
        Connection.responses=[Response(503,b'private'),Response(429,b'private')]
        self.call();self.assertEqual(p.provider_error(),'AI_PROVIDER_RATE_LIMITED')
        self.assertEqual(p.usage_snapshot()['generationCalls'],2)

    def test_server_can_put_the_fallback_first_while_the_primary_circuit_is_open(self):
        with patch.dict(os.environ,{'RAG_GENERATION_ORDER':'fallback-first'}):
            self.reset(Response(503,b'private'),Response(body=OPENAI))
            meta,result=self.call()
        self.assertIsNotNone(result)
        self.assertEqual(self.hosts(),[GOOGLE_HOST,OPENAI_HOST])

    def test_gemini_primary_with_openai_fallback(self):
        with patch.dict(os.environ,{'RAG_GENERATION_PROVIDER':'gemini','RAG_GENERATION_FALLBACK':'openai'}):
            self.reset(Response(503,b'private'),Response(body=OPENAI))
            meta,result=self.call()
        self.assertEqual(result['candidates'][0]['content']['parts'][0]['text'],'{"a":"ok"}')
        self.assertEqual(self.hosts(),[GOOGLE_HOST,OPENAI_HOST])

    def test_without_a_fallback_a_capacity_failure_is_a_single_attempt(self):
        with patch.dict(os.environ,{'RAG_GENERATION_PROVIDER':'gemini','RAG_GENERATION_FALLBACK':'none'}):
            self.reset(Response(503,b'private'))
            meta,result=self.call()
        self.assertIsNone(result)
        self.assertEqual(p.usage_snapshot()['generationCalls'],1)
        self.assertEqual(p.provider_error(),'AI_PROVIDER_UNAVAILABLE')

    def test_invalid_configuration_is_rejected_before_any_request(self):
        for env in [{'RAG_GENERATION_FALLBACK':'openai'},{'RAG_GENERATION_FALLBACK':'anthropic'},
                    {'RAG_GENERATION_ORDER':'random'}]:
            with patch.dict(os.environ,env),self.assertRaises(ValueError):self.call()
        self.assertEqual(Connection.instances,[])

if __name__=='__main__':unittest.main()
