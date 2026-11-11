"""Worker classification without external calls, credentials, corpus or historical evaluation answers."""
import datetime
import json
import os
import sys
import types
import unittest
from unittest.mock import patch
from doggabi_rag import provider,worker

class WorkerErrorTests(unittest.TestCase):
    def setUp(self):
        env=patch.dict(os.environ,{'RAG_GENERATION_PROVIDER':'gemini','RAG_GENERATION_FALLBACK':'none'})
        env.start();self.addCleanup(env.stop)
    def request(self):
        return {'protocolVersion':1,'requestId':'11111111-1111-4111-8111-111111111111',
                'siteId':'JEONGNEUNG','storyId':'test-story','question':'synthetic question', 'recentTurns':[],
                'deadlineAt':(datetime.datetime.now(datetime.timezone.utc)+datetime.timedelta(seconds=10)).isoformat().replace('+00:00','Z')}
    def test_upstream_error_category_survives_worker_without_body_or_extra_calls(self):
        for status,error in [(503,'AI_PROVIDER_UNAVAILABLE'),(429,'AI_PROVIDER_RATE_LIMITED'),(401,'AI_PROVIDER_FAILED')]:
            class Engine:
                def answer(self,question):
                    provider.post(provider.ANSWER_MODEL,'generateContent',{},'AIzaSYNTHETIC000000000')
                    return {'state':'FAILED','result':None,'error':'AI_PROCESSING_FAILED'}
            settings=types.SimpleNamespace(site_id='JEONGNEUNG',story_id='test-story',manifest_path=None)
            planner=types.ModuleType('doggabi_rag._planner');planner.create_engine=lambda:Engine()
            with patch.object(worker,'load_settings',return_value=settings),patch.object(worker,'read_document',return_value={}), \
                 patch.dict(sys.modules,{'doggabi_rag._planner':planner}), \
                 patch.object(provider,'_exchange',return_value=(status,b'PRIVATE_ERROR_BODY',False)) as exchange:
                result=worker.run(self.request())
            self.assertEqual(result['error'],error);self.assertIsNone(result['result'])
            self.assertEqual(result['usage']['generationCalls'],1);self.assertEqual(exchange.call_count,1)
            self.assertNotIn('PRIVATE_ERROR_BODY',json.dumps(result))
    def test_invalid_request_does_not_reuse_previous_provider_error_or_call_network(self):
        provider._trace=[{'httpStatus':503}]
        with patch.object(provider,'_exchange',side_effect=AssertionError('network not allowed')):
            result=worker.run({'invalid':'request'})
        self.assertEqual(result['error'],'AI_PROVIDER_FAILED');self.assertIsNone(result['usage']['generationCalls'])
if __name__=='__main__':unittest.main()
