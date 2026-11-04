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
    private final AiPresencePolicy presence;
    private final AiSettings settings;
    private final Clock clock;
    private final JsonMapper mapper;
    private final TransactionTemplate tx;
    private final Map<String,String> active=new HashMap<>();
    private final Map<String,Memory> memory=new HashMap<>();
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
        final String uid; final Question question; Instant touched; Result result; boolean reported;
        Memory(String uid,Question q,Instant now) { this.uid=uid;question=q;touched=now; }
    }
    AiQuestionService(AiRepository repo,RagGateway gateway,AiEvidenceCatalog catalog,AiPresencePolicy presence,
                      AiSettings settings,Clock clock,JsonMapper mapper,TransactionTemplate tx,AiStoreLock storeLock) {
        this.repo=repo;this.gateway=gateway;this.catalog=catalog;this.presence=presence;
        this.settings=settings;this.clock=clock;this.mapper=mapper;this.tx=tx;
        tx.executeWithoutResult(s->{for(Row r:repo.unfinished()) terminal(r,State.RESULT_UNAVAILABLE,"AI_RESULT_UNAVAILABLE");});
    }
    synchronized View create(String uid,Question q,Presence proof) {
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
        presence.verify(q.siteId(),proof,clock.instant());
        if(active.containsKey(uid)) throw new AiException(409,"AI_REQUEST_IN_PROGRESS");
        SessionKey key=new SessionKey(uid,q.chatSessionId());
        Session session=sessions.get(key);
        if(session!=null && (!session.context.equals(q.contextId()) || !session.site.equals(q.siteId()) || !session.story.equals(q.storyId())))
            throw new AiException(400,"AI_CONTEXT_MISMATCH");
        turns(uid,q);
        Instant now=clock.instant();String day=day(now),month=month(now);
        String id=UUID.randomUUID().toString();
        Row row=new Row(id,uid,q.clientRequestId(),fingerprint,q.contextId(),q.chatSessionId(),q.siteId(),q.storyId(),
                State.PROCESSING,null,Charge.RESERVED,null,day,time(now),time(now.plus(settings.deadline())),
                time(now.plus(settings.metadataRetention())),q.retryOfRequestId(),null);
        tx.executeWithoutResult(s->{
            repo.member(uid);
            if(repo.daily(uid,day)>=settings.dailyLimit()) throw new AiException(429,"AI_DAILY_LIMIT",time(now.atZone(KST).toLocalDate().plusDays(1).atStartOfDay(KST).toInstant()));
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
    }
    /** Call only after the team's report transaction commits successfully. No public bypass endpoint. */
    synchronized void excludeReportedAnswer(String uid,String answerId) {
        String id=answerIndex.get(answerId);Memory m=id==null?null:memory.get(id);
        if(m==null || !m.uid.equals(uid)) return;
        m.reported=true;
        Session session=sessions.get(new SessionKey(uid,m.question.chatSessionId()));
        if(session!=null) session.revision++;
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
                input=new RagGateway.Input(id,r.siteId(),r.storyId(),m.question.question(),recent,Instant.parse(r.deadlineAt()));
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
            result.add(new Turn(aid,m.question.question(),m.result.text()));
        }
        return List.copyOf(result);
    }
    private String fingerprint(Question q) {
        try {
            byte[] canonical=mapper.writeValueAsBytes(List.of(q.contextId(),q.chatSessionId(),q.siteId(),q.storyId(),q.question(),q.recentAnswerIds()));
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
        sessions.entrySet().removeIf(e->!now.isBefore(e.getValue().touched.plus(settings.sessionIdle())) || !repo.active(e.getKey().uid()));
    }
    private static String day(Instant now) {return now.atZone(KST).toLocalDate().toString();}
    private static String month(Instant now) {return now.atZone(KST).toLocalDate().toString().substring(0,7);}
    @PreDestroy synchronized void close() {executor.shutdownNow();memory.clear();answerIndex.clear();sessions.clear();}
}
