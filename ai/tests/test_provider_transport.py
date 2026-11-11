"""Offline transport regression checks; no credentials, real model calls or historical fixtures."""
import http.client
import json
import os
import ssl
import socket
import time
import unittest
from unittest.mock import patch
from doggabi_rag import provider as p

KEY='AIzaSYNTHETICTEST000000000000'
class Socket:
    def __init__(self): self.timeouts=[]
    def settimeout(self,value): self.timeouts.append(value)
class Response:
    def __init__(self,status=200,body=b'{"usageMetadata":{"totalTokenCount":4}}',declared=None):
        self.status=status;self.body=body;self.offset=0;self.will_close=False;self.declared=declared
    def getheader(self,name):return self.declared
    def isclosed(self):return self.offset>=len(self.body)
    def read1(self,size):
        data=self.body[self.offset:self.offset+size];self.offset+=len(data);return data
class Connection:
    responses=[];instances=[]
    def __init__(self,*args,**kwargs):
        self.args=args;self.kwargs=kwargs;self.sock=Socket();self.requests=[];self.closed=False
        self.instances.append(self)
    def connect(self):pass
    def close(self):self.closed=True
    def request(self,*args,**kwargs):self.requests.append((args,kwargs))
    def getresponse(self):
        r=self.responses.pop(0)
        if isinstance(r,Exception):raise r
        return r
class TransportTests(unittest.TestCase):
    def setUp(self):
        # Gemini transport alone: no provider replacement in these checks.
        env=patch.dict(os.environ,{'RAG_GENERATION_PROVIDER':'gemini','RAG_GENERATION_FALLBACK':'none'})
        env.start();self.addCleanup(env.stop)
        Connection.responses=[];Connection.instances=[];p.set_deadline(time.monotonic()+15)
        self.mock=patch.object(p.http.client,'HTTPSConnection',Connection);self.mock.start();self.addCleanup(self.mock.stop)
        self.addCleanup(p._close_connection)
    def call(self,method='generateContent'):
        return p.post(p.EMBED_MODEL if method=='embedContent' else p.ANSWER_MODEL,method,{'contents':[]},KEY)
    def test_three_calls_reuse_verified_tls_without_retries_and_only_within_request(self):
        Connection.responses=[Response(),Response(),Response()]
        for method in ['generateContent','embedContent','generateContent']:self.assertIsNotNone(self.call(method)[1])
        self.assertEqual(len(Connection.instances),1)
        c=Connection.instances[0];self.assertEqual(len(c.requests),3)
        self.assertTrue(c.kwargs['context'].check_hostname);self.assertEqual(c.kwargs['context'].verify_mode,ssl.CERT_REQUIRED)
        self.assertEqual(c.args,('generativelanguage.googleapis.com',))
        self.assertEqual([e['connectionReused'] for e in p.usage_snapshot()['providerCalls']],[False,True,True])
        self.assertEqual([e['stage'] for e in p.usage_snapshot()['providerCalls']],['planning','embedding','answer'])
        p.set_deadline(time.monotonic()+15);self.assertTrue(c.closed);self.assertNotIn('providerCalls',p.usage_snapshot())
    def test_provider_capacity_and_quota_are_distinct_and_error_body_never_retained(self):
        for status,code in [(503,'AI_PROVIDER_UNAVAILABLE'),(429,'AI_PROVIDER_RATE_LIMITED')]:
            p.set_deadline(time.monotonic()+15);Connection.responses=[Response(status,b'private-echo-'+KEY.encode())]
            meta,result=self.call();self.assertIsNone(result);self.assertEqual(p.provider_error(),code)
            self.assertNotIn(KEY,json.dumps(p.usage_snapshot()));self.assertNotIn('private-echo',json.dumps(meta))
            self.assertEqual(meta['attempts'],1);self.assertEqual(meta['automatic_retries'],0)
    def test_broken_reused_connection_is_not_replayed(self):
        Connection.responses=[Response(),http.client.RemoteDisconnected('private-data')]
        self.call();meta,result=self.call('embedContent')
        self.assertIsNone(result);self.assertEqual(meta['status'],'transport_failed')
        self.assertEqual(p.usage_snapshot()['providerCalls'][-1]['failureKind'],'disconnected')
        self.assertEqual(len(Connection.instances),1);self.assertEqual(len(Connection.instances[0].requests),2)
        self.assertTrue(Connection.instances[0].closed)
    def test_oversized_response_is_rejected_and_connection_closed(self):
        Connection.responses=[Response(body=b'x'*(p.MAX_RESPONSE_BYTES+1))]
        meta,result=self.call();self.assertIsNone(result);self.assertEqual(meta['status'],'invalid_http_response')
        self.assertTrue(Connection.instances[0].closed)
    def test_bad_declared_length_and_invalid_json_are_failures_not_evidence_shortage(self):
        for r in [Response(body=b'{}',declared='3'),Response(body=b'invalid json')]:
            p.set_deadline(time.monotonic()+15);Connection.responses=[r];meta,result=self.call();self.assertIsNone(result)
            self.assertIn(meta['status'],['invalid_http_response','invalid_json_response'])
    def test_slow_dns_is_bounded_and_cannot_send_late_request(self):
        original=Connection.connect
        def slow(connection):time.sleep(.15)
        with patch.object(Connection,'connect',slow):
            with self.assertRaises(TimeoutError):
                p._exchange('/v1beta/models/test',b'{}',KEY,time.monotonic()+.03)
        time.sleep(.18)
        self.assertEqual(Connection.instances[0].requests,[])
        self.assertTrue(Connection.instances[0].closed)
    def test_timeout_closes_connection_and_preserves_attempt_without_retry(self):
        Connection.responses=[TimeoutError('private-timeout-detail')]
        with self.assertRaises(TimeoutError):self.call()
        self.assertEqual(len(Connection.instances[0].requests),1)
        self.assertTrue(Connection.instances[0].closed)
        self.assertEqual(p.usage_snapshot()['providerCalls'][0]['outcome'],'timeout')
        self.assertIsNone(p.usage_snapshot()['totalTokens'])
    def test_server_closing_connection_opens_a_new_one_only_for_next_logical_call(self):
        first=Response();first.will_close=True;Connection.responses=[first,Response()]
        self.call();self.assertTrue(Connection.instances[0].closed);self.call('embedContent')
        self.assertEqual(len(Connection.instances),2)
        self.assertEqual([e['connectionReused'] for e in p.usage_snapshot()['providerCalls']],[False,False])
    def test_network_failures_have_fixed_phase_and_kind_without_secret_or_replay(self):
        for error,kind in [(socket.gaierror(-2,'secret-host'), 'dns'),
                           (ssl.SSLCertVerificationError(1,'secret-cert'), 'certificate'),
                           (ConnectionResetError('secret-reset'), 'reset')]:
            p.set_deadline(time.monotonic()+15)
            with patch.object(Connection,'connect',side_effect=error):
                meta,result=self.call('embedContent')
            event=p.usage_snapshot()['providerCalls'][0]
            self.assertIsNone(result);self.assertEqual(meta['status'],'transport_failed')
            self.assertEqual((event['failurePhase'],event['failureKind']),('connect',kind))
            self.assertEqual(p.usage_snapshot()['embeddingCalls'],1)
            self.assertNotIn('secret',json.dumps(p.usage_snapshot()))
    def test_headers_and_body_faults_are_separate_and_do_not_become_success(self):
        for location in ['headers','body']:
            p.set_deadline(time.monotonic()+15)
            response=Response()
            if location=='body':
                response.read1=lambda size: (_ for _ in ()).throw(ConnectionResetError('secret'))
                Connection.responses=[response]
            else:Connection.responses=[TimeoutError('secret')]
            if location=='headers':
                with self.assertRaises(TimeoutError):self.call()
            else:self.assertIsNone(self.call()[1])
            event=p.usage_snapshot()['providerCalls'][0]
            self.assertEqual(event['failurePhase'],location)
            self.assertIn(location,event['phaseTimings'])
            self.assertNotIn('secret',json.dumps(event))
            self.assertEqual(p.usage_snapshot()['generationCalls'],1)
    def test_success_phase_timings_do_not_contain_private_data(self):
        Connection.responses=[Response()];self.call()
        event=p.usage_snapshot()['providerCalls'][0]
        self.assertEqual(set(event['phaseTimings']),{'connect','send','headers','body'})
        self.assertNotIn('failureKind',event)
        self.assertTrue(all(type(v) is int and v>=0 for v in event['phaseTimings'].values()))
    def test_expired_deadline_and_call_cap_prevent_more_requests(self):
        Connection.responses=[Response(),Response()];self.call();self.call()
        with self.assertRaises(RuntimeError):self.call()
        self.assertEqual(len(Connection.instances[0].requests),2)
        p._deadline=time.monotonic()-1
        with self.assertRaises(TimeoutError):self.call('embedContent')
        self.assertEqual(len(Connection.instances[0].requests),2)
if __name__=='__main__':unittest.main()
