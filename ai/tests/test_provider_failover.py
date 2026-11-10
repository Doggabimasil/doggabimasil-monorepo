"""Approved experiment only: serial replacement under the original request deadline."""
import json
import os
import time
import unittest
from unittest.mock import patch
from doggabi_rag import provider as p, _openai as o
from test_provider_transport import Connection, Response
from test_openai_transport import PAYLOAD, KEY, GEMINI

GOOGLE = json.dumps({'candidates':[{'finishReason':'STOP','content':{'parts':[{'text':'{"a":"ok"}'}]}}],
                     'usageMetadata':{'totalTokenCount':7}}).encode()

class FailoverTests(unittest.TestCase):
    def setUp(self):
        self.env=patch.dict(os.environ,{'RAG_GENERATION_PROVIDER':'openai','OPENAI_API_KEY':KEY,
                                       'RAG_EXPERIMENTAL_FAILOVER':'true','RAG_ALLOW_UNAPPROVED_CONTENT':'true'})
        self.env.start();self.addCleanup(self.env.stop)
        os.environ.pop('OPENAI_API_KEY_FILE',None)
        Connection.responses=[];Connection.instances=[]
        self.net=patch.object(p.http.client,'HTTPSConnection',Connection)
        self.net.start();self.addCleanup(self.net.stop)
        self.addCleanup(o.reset);self.addCleanup(p._close_connection)
        p.set_deadline(time.monotonic()+15)

    def call(self):return p.post(p.ANSWER_MODEL,'generateContent',PAYLOAD,GEMINI)

    def test_slow_primary_is_closed_then_replaced_once_under_same_deadline(self):
        Connection.responses=[TimeoutError(),Response(body=GOOGLE)]
        deadline=p._deadline
        meta,result=self.call()
        self.assertIsNotNone(result);self.assertEqual(p._deadline,deadline)
        self.assertTrue(Connection.instances[0].closed)
        self.assertEqual([c.args[0] for c in Connection.instances],['api.openai.com','generativelanguage.googleapis.com'])
        self.assertEqual(p.usage_snapshot()['generationCalls'],2)
        self.assertEqual([x['outcome'] for x in p.usage_snapshot()['providerCalls']],['timeout','response_received'])

    def test_two_generation_stages_allow_four_actual_attempts_and_only_one_embedding(self):
        Connection.responses=[Response(503,b'private provider error'),Response(body=GOOGLE),Response(),
                              TimeoutError(),Response(body=GOOGLE)]
        self.call();p.post(p.EMBED_MODEL,'embedContent',{},GEMINI);self.call()
        usage=p.usage_snapshot()
        self.assertEqual((usage['generationCalls'],usage['embeddingCalls']),(4,1))
        self.assertEqual([e['stage'] for e in usage['providerCalls']],['planning','planning','embedding','answer','answer'])
        self.assertEqual(len(usage['providerCalls']),5)
        with self.assertRaises(RuntimeError):self.call()
        with self.assertRaises(RuntimeError):p.post(p.EMBED_MODEL,'embedContent',{},GEMINI)
        self.assertEqual(sum(len(c.requests) for c in Connection.instances),5)

    def test_auth_quota_and_invalid_output_never_trigger_replacement(self):
        for response in [Response(401,b'private'),Response(429,b'private'),Response(body=b'{}')]:
            p.set_deadline(time.monotonic()+15);Connection.responses=[response];Connection.instances=[]
            meta,result=self.call()
            self.assertIsNone(result)
            self.assertEqual(p.usage_snapshot()['generationCalls'],1)
            self.assertEqual(len(Connection.instances[0].requests),1)

    def test_replacement_failure_is_not_retried_or_misclassified_as_the_previous_503(self):
        Connection.responses=[Response(503,b'private'),Response(429,b'private')]
        self.call();self.assertEqual(p.provider_error(),'AI_PROVIDER_RATE_LIMITED')
        self.assertEqual(p.usage_snapshot()['generationCalls'],2)
        self.assertEqual(len(p.usage_snapshot()['providerCalls']),2)

    def test_experiment_is_rejected_without_explicit_internal_configuration(self):
        for key,value in [('RAG_ALLOW_UNAPPROVED_CONTENT','false'),('RAG_GENERATION_PROVIDER','gemini')]:
            with patch.dict(os.environ,{key:value}):
                with self.assertRaises(ValueError):self.call()
        with patch.dict(os.environ,{'RAG_EXPERIMENTAL_FAILOVER':'yes'}):
            with self.assertRaises(ValueError):self.call()
        self.assertEqual(Connection.instances,[])

if __name__=='__main__':unittest.main()
