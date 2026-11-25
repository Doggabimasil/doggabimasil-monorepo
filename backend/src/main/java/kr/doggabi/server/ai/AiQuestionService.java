package kr.doggabi.server.ai;

import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static kr.doggabi.server.ai.AiTypes.*;

@Service
final class AiQuestionService {
    private static final ZoneId KST=ZoneId.of("Asia/Seoul");
    private final AiRepository repo;
    private final RagGateway gateway;
    private final AiEvidenceCatalog catalog;
    private final AiSettings settings;
    private final Clock clock;
    private final JsonMapper mapper;
    private final TransactionTemplate tx;
    private final AiProviderGuard guard;
    private final Map<String,String> active=new HashMap<>();
    private final Map<String,Memory> memory=new LinkedHashMap<>();
    private final Map<String,AiSummaryBridge.Preview> previews=new HashMap<>();
    private final Map<String,String> previewOwners=new HashMap<>();
    private final Map<String,String> answerIndex=new HashMap<>();
    private final Map<SessionKey,Session> sessions=new HashMap<>();
    private final ThreadPoolExecutor executor=new ThreadPoolExecutor(3,3,0,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(3),r->{Thread t=new Thread(r,"ai-question");t.setDaemon(true);return t;});
    private record SessionKey(String uid,String id) {}
    private static final class Session {
        final String context,site,story; Instant touched; long revision;
        Session(Question q,Instant now) { context=q.contextId();site=q.siteId();story=q.storyId();touched=now; }
    }
    private static final class Memory {
        final String uid; final Question question; Instant touched; Result result; boolean reported; List<AiEvidenceCatalog.Fact> facts=List.of();
        /** Korean question and answer behind a rendered (English/Chinese) answer; null for a Korean answer. */
        String sourceQuestion,sourceAnswer;
        Memory(String uid,Question q,Instant now) { this.uid=uid;question=q;touched=now; }
    }
    AiQuestionService(AiRepository repo,RagGateway gateway,AiEvidenceCatalog catalog,
                      AiSettings settings,Clock clock,JsonMapper mapper,TransactionTemplate tx,AiStoreLock storeLock,
                      AiProviderGuard guard) {
        this.guard=guard;
        this.repo=repo;this.gateway=gateway;this.catalog=catalog;
        this.settings=settings;this.clock=clock;this.mapper=mapper;this.tx=tx;
        tx.executeWithoutResult(s->{for(Row r:repo.unfinished()) terminal(r,State.RESULT_UNAVAILABLE,"AI_RESULT_UNAVAILABLE");});
    }
    synchronized View create(String uid,Question q) {
        sweep();repo.member(uid);repo.story(q.siteId(),q.storyId());
        if(settings.fingerprintKey().length==0) throw new AiException(503,"AI_NOT_CONFIGURED");
        String fingerprint=fingerprint(q);
        Row prior=repo.byClient(uid,q.clientRequestId());
        if(prior!=null) {
            if(!prior.fingerprint().equals(fingerprint) || !Objects.equals(prior.retryOfRequestId(),q.retryOfRequestId())) throw new AiException(409,"AI_REQUEST_ID_REUSED");
            return view(prior);
        }
        if(!gateway.ready() || !catalog.available(q.siteId(),q.storyId())) throw new AiException(503,"AI_CONTENT_NOT_READY");
        if(!q.recentAnswerIds().isEmpty() && !gateway.supportsContext())throw new AiException(400,"AI_CONTEXT_UNAVAILABLE");
        if(active.containsKey(uid)) throw new AiException(409,"AI_REQUEST_IN_PROGRESS");
        SessionKey key=new SessionKey(uid,q.chatSessionId());
        Session session=sessions.get(key);
        if(session!=null && (!session.context.equals(q.contextId()) || !session.site.equals(q.siteId()) || !session.story.equals(q.storyId())))
            throw new AiException(400,"AI_CONTEXT_MISMATCH");
        turns(uid,q);
        Instant now=clock.instant();String day=day(now),month=month(now);
        String id=UUID.randomUUID().toString();
        guard.checkAdmission();
        Row row=new Row(id,uid,q.clientRequestId(),fingerprint,q.contextId(),q.chatSessionId(),q.siteId(),q.storyId(),
                State.PROCESSING,null,Charge.RESERVED,null,day,time(now),time(now.plus(settings.deadline())),
                time(now.plus(settings.metadataRetention())),q.retryOfRequestId(),null);
        tx.executeWithoutResult(s->{
            repo.member(uid);
            if(repo.minute(uid,time(now.minusSeconds(60)))>=settings.minuteLimit())
                throw new AiException(429,"AI_RATE_LIMIT",time(Instant.parse(repo.oldestInMinute(uid,time(now.minusSeconds(60)))).plusSeconds(60)));
            monthly(month,now);
            if(q.retryOfRequestId()!=null) {
                Row original=repo.find(uid,q.retryOfRequestId());
                if(original==null) throw new AiException(404,"AI_REQUEST_NOT_FOUND");
                if(original.retryOfRequestId()!=null || repo.retried(original.requestId()))
                    throw new AiException(409,"AI_RETRY_EXHAUSTED");
                if(!Set.of(State.FAILED,State.TIMED_OUT,State.RESULT_UNAVAILABLE).contains(original.state())
                        || !original.contextId().equals(q.contextId()) || !original.chatSessionId().equals(q.chatSessionId())
                        || !original.siteId().equals(q.siteId()) || !original.storyId().equals(q.storyId()))
                    throw new AiException(409,"AI_RETRY_EXHAUSTED");
                // Retry identity excludes retryOfRequestId itself but covers the actual semantic input.
                if(!original.fingerprint().equals(fingerprint(q))) throw new AiException(409,"AI_RETRY_EXHAUSTED");
            }
            repo.reserve(uid,day);repo.insert(row);
        });
        guard.admitted();
        sessions.computeIfAbsent(key,k->new Session(q,now)).touched=now;
        memory.put(id,new Memory(uid,q,now));active.put(uid,id);
        try { executor.execute(()->run(uid,id)); }
        catch(RejectedExecutionException busy) { tx.executeWithoutResult(s->terminal(row,State.FAILED,"AI_SERVER_BUSY"));active.remove(uid,id); }
        return view(repo.find(uid,id));
    }
    synchronized View get(String uid,String id) {
        sweep();repo.member(uid);Row r=owned(uid,id);touch(r);return view(r);
    }
    synchronized View receipt(String uid,String id,String deliveryId) {
        sweep();repo.member(uid);Row r=owned(uid,id);
        if(r.deliveryId()==null || !r.deliveryId().equals(deliveryId)) throw new AiException(409,"AI_INVALID_RECEIPT");
        if(r.state()==State.COMPLETED) {touch(r);return view(r);}
        if(r.state()!=State.DELIVERY_PENDING || !clock.instant().isBefore(Instant.parse(r.deadlineAt()))) return view(r);
        Memory m=memory.get(id);
        if(m==null || m.result==null) {tx.executeWithoutResult(s->terminal(r,State.RESULT_UNAVAILABLE,"AI_RESULT_UNAVAILABLE"));return view(owned(uid,id));}
        boolean charge=Set.of(Status.ANSWERED,Status.PARTIAL,Status.INSUFFICIENT_EVIDENCE).contains(r.status());
        tx.executeWithoutResult(s->{repo.member(uid);repo.settle(r,charge);repo.state(r,State.COMPLETED,r.status(),
                charge?Charge.CHARGED:Charge.NOT_CHARGED,r.deliveryId(),null);});
        answerIndex.put(m.result.answerId(),id);touch(r);return view(owned(uid,id));
    }
    synchronized View cancel(String uid,String id) {
        sweep();repo.member(uid);Row r=owned(uid,id);
        if(r.state()==State.PROCESSING || r.state()==State.DELIVERY_PENDING)
            tx.executeWithoutResult(s->terminal(r,State.CANCELLED,null));
        return view(owned(uid,id));
    }
    synchronized void endSession(String uid,String sessionId) {
        repo.member(uid);
        for(var entry:new ArrayList<>(memory.entrySet())) {
            Memory m=entry.getValue();
            if(!m.uid.equals(uid) || !m.question.chatSessionId().equals(sessionId)) continue;
            Row r=repo.find(uid,entry.getKey());
            if(r!=null && (r.state()==State.PROCESSING || r.state()==State.DELIVERY_PENDING))
                tx.executeWithoutResult(s->terminal(r,State.CANCELLED,null));
            if(m.result!=null) answerIndex.remove(m.result.answerId());
            memory.remove(entry.getKey());
        }
        sessions.remove(new SessionKey(uid,sessionId));
        invalidatePreviews(uid,sessionId,null);
    }
    /** Call only after the team's report transaction commits successfully. No public bypass endpoint. */
    synchronized void excludeReportedAnswer(String uid,String answerId) {
        String id=answerIndex.get(answerId);Memory m=id==null?null:memory.get(id);
        if(m==null || !m.uid.equals(uid)) return;
        m.reported=true;
        invalidatePreviews(uid,m.question.chatSessionId(),answerId);
        Session session=sessions.get(new SessionKey(uid,m.question.chatSessionId()));
        if(session!=null) session.revision++;
    }
    private void invalidatePreviews(String uid,String sessionId,String answerId) {
        for(var p:new ArrayList<>(previews.values())) {
            if(uid.equals(previewOwners.get(p.previewId())) && sessionId.equals(p.chatSessionId())
                    && (answerId==null || p.answerIds().contains(answerId))) {
                previews.remove(p.previewId());previewOwners.remove(p.previewId());
            }
        }
    }
    synchronized AiSummaryBridge.Preview summarize(String uid,String clientId,String context,String sessionId,String site,String story) {
        sweep();requireSummaryMember(uid);
        String fingerprint=summaryFingerprint(context,sessionId,site,story);
        var old=repo.jdbc().queryForList("SELECT fingerprint,preview_id FROM ai_summary_requests WHERE uid=? AND client_request_id=?",uid,clientId);
        if(!old.isEmpty()) {
            if(!fingerprint.equals(old.get(0).get("fingerprint")))throw new AiException(409,"AI_REQUEST_ID_REUSED");
            return preview(uid,(String)old.get(0).get("preview_id"));
        }
        Session session=sessions.get(new SessionKey(uid,sessionId));
        if(session==null || !session.context.equals(context) || !session.site.equals(site) || !session.story.equals(story))
            throw new AiException(409,"AI_CONTEXT_UNAVAILABLE");
        if(active.containsKey(uid))throw new AiException(409,"AI_REQUEST_IN_PROGRESS");
        // Newest delivered, unreported facts first; chronological order within an answer.
        var entries=new ArrayList<>(memory.entrySet());Collections.reverse(entries);
        List<String> texts=new ArrayList<>(),answerIds=new ArrayList<>();
        LinkedHashMap<String,Source> sources=new LinkedHashMap<>();
        String version=null;
        // The summary speaks the language of the newest answer it uses and takes only answers in that
        // language, whatever the app language is: a summary never mixes languages.
        String language=null;
        for(var e:entries) {
            Memory m=e.getValue();Row r=repo.find(uid,e.getKey());
            if(r==null || r.state()!=State.COMPLETED || !m.uid.equals(uid) || m.reported || m.result==null
                    || !m.result.summaryEligible() || (language!=null && !language.equals(m.result.language()))
                    || !m.question.chatSessionId().equals(sessionId)
                    || !m.question.contextId().equals(context) || !m.question.siteId().equals(site)
                    || !m.question.storyId().equals(story))continue;
            if(!catalog.currentVersion(site,story,m.result.contentVersion()))throw new AiException(409,"AI_CONTEXT_UNAVAILABLE");
            if(version==null)version=m.result.contentVersion();
            if(!version.equals(m.result.contentVersion()))throw new AiException(409,"AI_CONTEXT_UNAVAILABLE");
            boolean used=false;
            for(var fact:m.facts) {
                if(texts.contains(fact.text()))continue;
                texts.add(fact.text());used=true;
                for(Source source:fact.sources()) sources.merge(source.sourceId(),source,(a,b)->{
                    var chunks=new LinkedHashSet<>(a.chunkIds());chunks.addAll(b.chunkIds());
                    var quotes=new LinkedHashSet<>(List.of(a.evidence().split("\\n")));quotes.addAll(List.of(b.evidence().split("\\n")));
                    return new Source(a.sourceId(),List.copyOf(chunks),a.title(),a.publisher(),a.url(),String.join("\n",quotes));
                });
                if(texts.size()==3)break;
            }
            if(used){answerIds.add(m.result.answerId());language=m.result.language();}
            if(texts.size()==3)break;
        }
        if(texts.isEmpty())throw new AiException(409,"AI_SUMMARY_NO_VALID_ANSWERS");
        Instant now=clock.instant();String day=day(now);
        String id=UUID.randomUUID().toString();
        var p=new AiSummaryBridge.Preview(id,context,sessionId,site,story,String.join("zh-CN".equals(language)?"":" ",texts),List.copyOf(sources.values()),
                List.copyOf(answerIds),version,time(now.plus(settings.sessionIdle())),"VERIFIED_FACT_EXTRACT_V1");
        tx.executeWithoutResult(s->{
            requireSummaryMember(uid);
            int count=repo.jdbc().queryForObject("SELECT COUNT(*) FROM ai_summary_requests WHERE uid=? AND quota_day=?",Integer.class,uid,day);
            if(count>=5)throw new AiException(429,"AI_SUMMARY_DAILY_LIMIT",time(now.atZone(KST).toLocalDate().plusDays(1).atStartOfDay(KST).toInstant()));
            if(repo.minute(uid,time(now.minusSeconds(60)))>=settings.minuteLimit())throw new AiException(429,"AI_RATE_LIMIT",time(Instant.parse(repo.oldestInMinute(uid,time(now.minusSeconds(60)))).plusSeconds(60)));
            repo.jdbc().update("INSERT INTO ai_summary_requests VALUES(?,?,?,?,?,?,?)",uid,clientId,fingerprint,id,day,time(now),time(now.plus(settings.metadataRetention())));
        });
        previews.put(id,p);previewOwners.put(id,uid);session.touched=now;
        for(String answerId:answerIds){Memory m=memory.get(answerIndex.get(answerId));if(m!=null)m.touched=now;}
        return p;
    }
    private String summaryFingerprint(String context,String session,String site,String story) {
        try {
            if(settings.fingerprintKey().length==0)throw new IllegalStateException();
            Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(settings.fingerprintKey(),"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(mapper.writeValueAsBytes(List.of(context,session,site,story))));
        }catch(Exception invalid){throw new AiException(503,"AI_NOT_CONFIGURED");}
    }
    private void requireSummaryMember(String uid) {
        var rows=repo.jdbc().queryForList("SELECT status FROM users WHERE uid=?",uid);
        if(rows.isEmpty())throw new AiException(403,"AUTH_MEMBER_REQUIRED");
        if(!"active".equals(rows.get(0).get("status")))throw new AiException(403,"AUTH_ACCOUNT_DELETING");
    }
    synchronized AiSummaryBridge.Preview preview(String uid,String id) {
        sweep();requireSummaryMember(uid);
        var p=previews.get(id);
        if(p==null || !uid.equals(previewOwners.get(id)) || !validPreview(uid,p))throw new AiException(410,"AI_SUMMARY_PREVIEW_INVALID");
        return p;
    }
    private boolean validPreview(String uid,AiSummaryBridge.Preview p) {
        Session s=sessions.get(new SessionKey(uid,p.chatSessionId()));
        if(s==null || !clock.instant().isBefore(Instant.parse(p.expiresAt())) || !catalog.currentVersion(p.siteId(),p.storyId(),p.contentVersion()))return false;
        for(String aid:p.answerIds()) {
            String id=answerIndex.get(aid);Memory m=id==null?null:memory.get(id);Row r=id==null?null:repo.find(uid,id);
            if(m==null || m.reported || r==null || r.state()!=State.COMPLETED || m.result==null || !m.result.summaryEligible()
                    || !m.uid.equals(uid) || !r.storyId().equals(p.storyId()) || !r.contextId().equals(p.contextId())
                    || !r.chatSessionId().equals(p.chatSessionId()) || !r.siteId().equals(p.siteId()))return false;
        }
        return !p.answerIds().isEmpty();
    }
    synchronized <T> T commitPreview(String uid,String story,String id,java.util.function.Function<AiSummaryBridge.Preview,T> write) {
        return commitPreview(uid,story,id,Optional::empty,write);
    }
    synchronized <T> T commitPreview(String uid,String story,String id,
                                     java.util.function.Supplier<Optional<T>> replay,
                                     java.util.function.Function<AiSummaryBridge.Preview,T> write) {
        // One lock order everywhere: session monitor -> DB transaction. No check-then-save HTTP gap.
        if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Call summary bridge before opening a collection transaction");
        sweep();boolean[] consumed={false};
        T result=tx.execute(s->{
            requireSummaryMember(uid);
            Optional<T> previous=replay.get();
            if(previous.isPresent())return previous.get();
            AiSummaryBridge.Preview p=previews.get(id);
            if(p==null || !uid.equals(previewOwners.get(id)) || !p.storyId().equals(story) || !validPreview(uid,p))
                throw new AiSummaryBridge.InvalidPreview();
            T saved=write.apply(p);consumed[0]=true;return saved;
        });
        if(consumed[0]){previews.remove(id);previewOwners.remove(id);}
        return result;
    }
    record Report(String reportId,String answerId,String state,boolean replayed,String reviewDueAt,String purgeAt) {}
    synchronized Report report(String uid,String clientId,String answerId,String reason,String detail) {
        sweep();repo.member(uid);
        var prior=repo.jdbc().queryForList("SELECT report_id,answer_id,reason,detail,created_at,purge_at FROM reports WHERE principal_uid=? AND client_report_id=?",uid,clientId);
        if(!prior.isEmpty()) {
            var r=prior.get(0);
            if(!answerId.equals(r.get("answer_id")) || !reason.equals(r.get("reason")) || !Objects.equals(detail,r.get("detail")))
                throw new AiException(409,"AI_REQUEST_ID_REUSED");
            return reportView(r,true);
        }
        String requestId=answerIndex.get(answerId);Memory m=requestId==null?null:memory.get(requestId);
        Row row=requestId==null?null:repo.find(uid,requestId);
        if(m==null || !m.uid.equals(uid) || row==null || row.state()!=State.COMPLETED || m.result==null)
            throw new AiException(404,"AI_ANSWER_NOT_FOUND");
        var existing=repo.jdbc().queryForList("SELECT report_id,answer_id,reason,detail,created_at,purge_at FROM reports WHERE principal_uid=? AND answer_id=?",uid,answerId);
        if(!existing.isEmpty()) {
            var r=existing.get(0);
            if(!reason.equals(r.get("reason")) || !Objects.equals(detail,r.get("detail")))throw new AiException(409,"AI_ANSWER_ALREADY_REPORTED");
            throw new AiException(409,"AI_ANSWER_ALREADY_REPORTED");
        }
        if(!Set.of("wrong_fact","no_source","inappropriate","etc").contains(reason))throw new AiException(400,"AI_INVALID_REPORT");
        Instant now=clock.instant();
        String sources=mapper.writeValueAsString(m.result.sources());
        var sourceIds=mapper.writeValueAsString(m.result.sources().stream().map(Source::sourceId).toList());
        tx.executeWithoutResult(s->{
            repo.member(uid);
            // 다른 언어로 옮긴 답이면 한국어 원문 답과 그 언어도 함께 남긴다(운영자 검토용, 2026-11-24 결정).
            boolean translated=m.sourceAnswer!=null && !m.sourceAnswer.isBlank();
            repo.jdbc().update("INSERT INTO reports(uid,site_id,story_id,answer_text,source_ids,reason,detail,created_at,purge_at,principal_uid,client_report_id,answer_id,sources_json,answer_language,source_answer_text) VALUES((SELECT uid FROM users WHERE uid=?),?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    uid,row.siteId(),row.storyId(),m.result.text(),sourceIds,reason,detail,time(now),time(now.plus(Duration.ofDays(90))),uid,clientId,answerId,sources,
                    translated?m.result.language():null,translated?m.sourceAnswer:null);
        });
        // Exclusion happens only after the insert transaction commits; stored summaries are untouched.
        excludeReportedAnswer(uid,answerId);
        return reportView(repo.jdbc().queryForList("SELECT report_id,answer_id,reason,detail,created_at,purge_at FROM reports WHERE principal_uid=? AND client_report_id=?",uid,clientId).get(0),false);
    }
    private Report reportView(Map<String,Object> r,boolean replayed) {
        return new Report(r.get("report_id").toString(),r.get("answer_id").toString(),"RECEIVED",replayed,
                time(Instant.parse(r.get("created_at").toString()).plus(Duration.ofDays(3))),r.get("purge_at").toString());
    }
    private void run(String uid,String id) {
        RagGateway.Input input;
        long revision;
        try {
            synchronized(this) {
                sweep();Row r=repo.find(uid,id);Memory m=memory.get(id);
                if(r==null || r.state()!=State.PROCESSING || m==null) return;
                repo.member(uid);List<Turn> recent=turns(uid,m.question);
                Session session=sessions.get(new SessionKey(uid,r.chatSessionId()));
                if(session==null) throw new AiException(409,"AI_CONTEXT_UNAVAILABLE");
                revision=session.revision;
                Instant now=clock.instant();
                tx.executeWithoutResult(s->{monthly(month(now),now);repo.attempt(id,month(now),time(now));});
                input=new RagGateway.Input(id,r.siteId(),r.storyId(),m.question.question(),recent,Instant.parse(r.deadlineAt()),m.question.language());
            }
            RagGateway.Execution execution=gateway.execute(input);
            synchronized(this) {
                tx.executeWithoutResult(s->repo.finish(id,time(clock.instant()),execution));
                if(execution.errorCode()!=null)throw new AiException(502,execution.errorCode());
                sweep();Row r=repo.find(uid,id);Memory m=memory.get(id);
                if(r==null || r.state()!=State.PROCESSING || m==null) return;
                Session session=sessions.get(new SessionKey(uid,r.chatSessionId()));
                if(!repo.active(uid) || session==null || session.revision!=revision) {
                    tx.executeWithoutResult(s->terminal(r,State.FAILED,"AI_CONTEXT_UNAVAILABLE"));return;
                }
                Result result=catalog.validate(r.siteId(),r.storyId(),execution.answer());
                if(!clock.instant().isBefore(Instant.parse(r.deadlineAt()))) {
                    tx.executeWithoutResult(s->terminal(r,State.TIMED_OUT,"AI_TIMEOUT"));return;
                }
                String delivery=UUID.randomUUID().toString();
                tx.executeWithoutResult(s->repo.state(r,State.DELIVERY_PENDING,result.status(),Charge.PENDING,delivery,null));
                m.result=result;
                if(!"ko".equals(result.language())) {
                    m.sourceQuestion=execution.answer().path("sourceQuestion").asString();
                    m.sourceAnswer=execution.answer().path("sourceAnswer").asString();
                }
                m.facts=catalog.facts(r.siteId(),r.storyId(),execution.answer());
                active.remove(uid,id);
            }
        } catch(Exception failure) {
            synchronized(this) {
                Row r=repo.find(uid,id);
                tx.executeWithoutResult(s->{
                    repo.finish(id,time(clock.instant()),null);
                    if(r!=null && r.state()==State.PROCESSING) {
                        String code=failure instanceof AiException a?a.code:"AI_PROVIDER_FAILED";
                        terminal(r,code.equals("AI_TIMEOUT")?State.TIMED_OUT:State.FAILED,code);
                        if(failure instanceof AiException a)repo.retryAt(id,a.retryAt);
                    }
                });
            }
            if(failure instanceof InterruptedException) Thread.currentThread().interrupt();
        } finally { synchronized(this) {active.remove(uid,id);} }
    }
    private List<Turn> turns(String uid,Question q) {
        List<Turn> result=new ArrayList<>();int characters=0;
        for(String aid:q.recentAnswerIds()) {
            String id=answerIndex.get(aid);Memory m=id==null?null:memory.get(id);
            Row r=id==null?null:repo.find(uid,id);
            if(m==null || m.reported || r==null || r.state()!=State.COMPLETED || m.result==null
                    || !m.uid.equals(uid) || !r.contextId().equals(q.contextId())
                    || !r.chatSessionId().equals(q.chatSessionId()) || !r.storyId().equals(q.storyId())
                    || !r.siteId().equals(q.siteId())
                    || !Set.of(Status.ANSWERED,Status.PARTIAL,Status.NEEDS_CLARIFICATION).contains(m.result.status()))
                throw new AiException(400,"AI_CONTEXT_UNAVAILABLE");
            characters+=m.question.question().codePointCount(0,m.question.question().length());
            if(characters>settings.maxContextCharacters()) throw new AiException(400,"AI_CONTEXT_MISMATCH");
            // The worker reasons in Korean: a rendered answer is passed on as its Korean source.
            result.add(new Turn(aid,m.sourceQuestion!=null?m.sourceQuestion:m.question.question(),
                    m.sourceAnswer!=null?m.sourceAnswer:m.result.text()));
        }
        return List.copyOf(result);
    }
    private String fingerprint(Question q) {
        try {
            // Korean keeps the earlier canonical form, so retries from installed apps hash as before.
            byte[] canonical=mapper.writeValueAsBytes("ko".equals(q.language())
                    ?List.of(q.contextId(),q.chatSessionId(),q.siteId(),q.storyId(),q.question(),q.recentAnswerIds())
                    :List.of(q.contextId(),q.chatSessionId(),q.siteId(),q.storyId(),q.question(),q.recentAnswerIds(),q.language()));
            Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(settings.fingerprintKey(),"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(canonical));
        } catch(Exception e) {throw new AiException(503,"AI_NOT_CONFIGURED");}
    }
    private void monthly(String month,Instant now) {
        if(repo.monthly(month)>=settings.monthlyLimit())
            throw new AiException(429,"AI_MONTHLY_LIMIT",time(now.atZone(KST).toLocalDate().withDayOfMonth(1).plusMonths(1).atStartOfDay(KST).toInstant()));
    }
    private Row owned(String uid,String id) {Row r=repo.find(uid,id);if(r==null)throw new AiException(404,"AI_REQUEST_NOT_FOUND");return r;}
    private void touch(Row r) {
        Memory m=memory.get(r.requestId());if(m!=null)m.touched=clock.instant();
        Session session=sessions.get(new SessionKey(r.uid(),r.chatSessionId()));if(session!=null)session.touched=clock.instant();
    }
    private View view(Row r) {
        Memory m=memory.get(r.requestId());
        Result result=Set.of(State.DELIVERY_PENDING,State.COMPLETED).contains(r.state()) && m!=null?m.result:null;
        AiTypes.Error error=r.errorCode()==null?null:new AiException(200,r.errorCode(),repo.retryAt(r.requestId())).error();
        if(r.state()==State.COMPLETED && result==null) error=new AiTypes.Error("AI_COMPLETED_RESULT_EXPIRED",
                "완료한 답변 본문은 세션 종료 후 복구할 수 없어요.",false,null);
        return new View(r.requestId(),r.contextId(),r.chatSessionId(),r.siteId(),r.storyId(),r.state(),
                result,r.deliveryId(),r.charge()==Charge.RESERVED?Charge.PENDING:r.charge(),r.deadlineAt(),error);
    }
    private void terminal(Row r,State state,String code) {
        repo.settle(r,false);repo.state(r,state,r.status(),Charge.NOT_CHARGED,r.deliveryId(),code);
        Memory m=memory.remove(r.requestId());if(m!=null && m.result!=null) answerIndex.remove(m.result.answerId());
    }
    @Scheduled(fixedDelay=1000)
    synchronized void sweep() {
        Instant now=clock.instant();
        tx.executeWithoutResult(s->{
            for(Row r:repo.unfinished()) if(!now.isBefore(Instant.parse(r.deadlineAt()))) terminal(r,State.TIMED_OUT,"AI_TIMEOUT");
            for(Row r:repo.expired(time(now))) if(r.charge()==Charge.RESERVED || r.charge()==Charge.PENDING) repo.settle(r,false);
            repo.purge(time(now),day(now),month(now));
        });
        Iterator<Map.Entry<String,Memory>> entries=memory.entrySet().iterator();
        while(entries.hasNext()) {
            var entry=entries.next();Memory m=entry.getValue();
            if(!now.isBefore(m.touched.plus(settings.sessionIdle())) || !repo.active(m.uid)
                    || repo.find(m.uid,entry.getKey())==null) {
                if(m.result!=null)answerIndex.remove(m.result.answerId());entries.remove();
            }
        }
        for(var p:new ArrayList<>(previews.values())) {
            String uid=previewOwners.get(p.previewId());
            if(uid==null || !repo.active(uid) || !validPreview(uid,p)) {
                previews.remove(p.previewId());previewOwners.remove(p.previewId());
            }
        }
        sessions.entrySet().removeIf(e->!now.isBefore(e.getValue().touched.plus(settings.sessionIdle())) || !repo.active(e.getKey().uid()));
    }
    private static String day(Instant now) {return now.atZone(KST).toLocalDate().toString();}

    private static String month(Instant now) {return now.atZone(KST).toLocalDate().toString().substring(0,7);}
    @PreDestroy synchronized void close() {executor.shutdownNow();memory.clear();answerIndex.clear();sessions.clear();previews.clear();previewOwners.clear();}
}
