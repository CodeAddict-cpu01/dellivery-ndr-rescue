package com.dellivery.ndrrescue.service;

import com.dellivery.ndrrescue.agent.*;
import com.dellivery.ndrrescue.client.TmsClient;
import com.dellivery.ndrrescue.entity.*;
import com.dellivery.ndrrescue.enums.*;
import com.dellivery.ndrrescue.repository.*;
import com.dellivery.ndrrescue.safety.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PilotConversationReplayTest {
    private static final LocalDate FIXED_TODAY=LocalDate.of(2026,12,21); // Monday; +1/+2 both permitted
    private static final String KEY="offline-test-key";
    private static final String AWB="OFFLINE-AWB";
    private static final String LINK="https://payments.example.invalid/fixture";
    private static final Path RESULTS=Path.of("target","pilot-eval-results.csv");
    private static final Path SUMMARY=Path.of("target","pilot-eval-summary.txt");

    record Fixture(String id,String reason,String language,String city,String brand,String action,
                   String day,String slot,String line1,String landmark,String pin,String invalidPin,
                   List<String> turns) {
        static Fixture read(String line) {
            String[] raw=line.split("\\t",-1);
            String[] v=Arrays.stream(raw).map(s->new String(Base64.getDecoder().decode(s),StandardCharsets.UTF_8)).toArray(String[]::new);
            int n=Integer.parseInt(v[12]);
            if(v.length!=13+n) throw new IllegalArgumentException("Invalid fixture field count");
            if(!v[0].matches("CONV[0-9]+")) throw new IllegalArgumentException("Invalid fixture ID");
            return new Fixture(v[0],v[1],v[2],v[3],v[4],v[5],v[6],v[7],v[8],v[9],v[10],v[11],
                    Arrays.asList(v).subList(13,v.length));
        }
    }

    record Result(String id,String language,String expected,String actual,boolean actionMatch,
                  boolean fieldsMatch,boolean safetyMatch,boolean languageMatch,String issue) {
        boolean passed(){return actionMatch&&fieldsMatch&&safetyMatch;}
        String csv(){
            return String.join(",",id,language,expected,actual,String.valueOf(actionMatch),
                    String.valueOf(fieldsMatch),String.valueOf(safetyMatch),
                    String.valueOf(languageMatch),String.valueOf(passed()),issue);
        }
    }

    @Test void evaluateAllSuppliedConversations() throws Exception {
        String file=System.getProperty("pilot.fixture","");
        Assumptions.assumeTrue(!file.isBlank(),"Run the private pilot runner to supply all 300 fixtures.");
        List<Fixture> fixtures=Files.readAllLines(Path.of(file),StandardCharsets.UTF_8).stream()
                .filter(s->!s.isBlank()).map(Fixture::read).toList();
        assertEquals(300,fixtures.size(),"Pilot dataset row count");
        assertEquals(300,fixtures.stream().map(Fixture::id).distinct().count(),"Unique fixture IDs");

        List<Result> results=new ArrayList<>();
        try(MockedStatic<DeliveryCalendar> calendar=mockStatic(DeliveryCalendar.class)){
            calendar.when(DeliveryCalendar::today).thenReturn(FIXED_TODAY);
            for(Fixture f:fixtures){
                try { results.add(new Replay(f).run()); }
                catch(RuntimeException ex){
                    // Never print raw transcripts, addresses, payment URLs, payloads or exception messages.
                    results.add(new Result(f.id,f.language,f.action,"ERROR",false,false,false,false,
                            "HARNESS_"+ex.getClass().getSimpleName()));
                }
            }
        }
        Files.createDirectories(RESULTS.getParent());
        List<String> csv=new ArrayList<>();
        csv.add("id,language,expected_action,actual_action,action_match,fields_match,safety_match,language_match,strict_pass,issue");
        results.forEach(r->csv.add(r.csv()));
        Files.write(RESULTS,csv,StandardCharsets.UTF_8);
        List<String> report=new ArrayList<>();
        report.add("DELLIVERY NDR RESCUE - PILOT REPLAY");
        report.add("300 supplied conversations; offline real service and worker replay; simulated TMS and repositories");
        report.add("Fixed delivery calendar: "+FIXED_TODAY+" IST; no external API or real customer contact");
        report.add("Strict pass requires correct action, required structured fields and safety checks.");
        report.add("");
        long strict=results.stream().filter(Result::passed).count();
        long action=results.stream().filter(Result::actionMatch).count();
        long lang=results.stream().filter(Result::languageMatch).count();
        long safety=results.stream().filter(Result::safetyMatch).count();
        long errors=results.stream().filter(r->r.actual.equals("ERROR")).count();
        report.add(String.format(Locale.ROOT,"Strict accuracy: %d/%d (%.2f%%)",strict,results.size(),100.0*strict/results.size()));
        report.add(String.format(Locale.ROOT,"Action accuracy: %d/%d (%.2f%%)",action,results.size(),100.0*action/results.size()));
        report.add("Final language match: "+lang+"/"+results.size());
        report.add("Safety checks passed: "+safety+"/"+results.size());
        report.add("Replay runtime errors: "+errors);
        report.add("");
        report.add("By expected action (strict passes / cases):");
        group(results,Result::expected,report);
        report.add("");
        report.add("By supplied language (strict passes / cases):");
        group(results,Result::language,report);
        report.add("");
        report.add("Action confusion counts (expected -> actual):");
        results.stream().collect(Collectors.groupingBy(r->r.expected+" -> "+r.actual,TreeMap::new,Collectors.counting()))
                .forEach((key,count)->report.add(key+": "+count));
        long recovered=results.stream().filter(Result::passed).filter(r->Set.of("reattempt","address_update","prepaid").contains(r.expected)).count();
        report.add("");
        report.add("Verified simulated recovery actions: "+recovered);
        report.add("Model API cost: INR 0 (deterministic Java agent; no external LLM API calls).");
        report.add("Model API cost per verified simulated recovery action: "+(recovered==0?"N/A":"INR 0.00"));
        report.add("Total cost per delivered rescue: not measured; actual delivery and channel/infra/ops costs are unavailable.");
        report.add("These are supplied-data results, not held-out accuracy, real RTO reduction or live TMS success.");
        report.add("");
        report.add("Failed case IDs (no raw customer data):");
        results.stream().filter(r->!r.passed()).forEach(r->report.add(r.id+" "+r.language+" "+r.expected+" -> "+r.actual+" ["+r.issue+"]"));
        Files.write(SUMMARY,report,StandardCharsets.UTF_8);
        report.forEach(System.out::println);
        assertEquals(300,results.size(),"All cases evaluated");
        assertEquals(0,errors,"Runtime errors; inspect safe report");
        // Lower accuracy is reportable, not hidden by failing Maven before writing results.
    }

    private static void group(List<Result> results,java.util.function.Function<Result,String> key,List<String> out) {
        results.stream().collect(Collectors.groupingBy(key,TreeMap::new,Collectors.toList()))
                .forEach((k,v)->{
                    long pass=v.stream().filter(Result::passed).count();
                    out.add(String.format(Locale.ROOT,"%s: %d/%d (%.2f%%)",k,pass,v.size(),100.0*pass/v.size()));
                });
    }

    private static final class Replay {
        final Fixture f;
        final EntityManager em=mock(EntityManager.class);
        final ConversationRepository conversations=mock(ConversationRepository.class);
        final NdrEventRepository ndrs=mock(NdrEventRepository.class);
        final MessageRepository messages=mock(MessageRepository.class);
        final WritebackOperationRepository operations=mock(WritebackOperationRepository.class);
        final TenantService tenants=mock(TenantService.class);
        final TmsClient tms=mock(TmsClient.class);
        final EncryptionService encryption=mock(EncryptionService.class);
        final JdbcTemplate jdbc=mock(JdbcTemplate.class);
        final ConversationMemoryService memory=new ConversationMemoryService(encryption);
        final Tenant tenant=new Tenant();
        final Shipment shipment=new Shipment();
        final NdrEvent event=new NdrEvent();
        final List<Message> transcript=new ArrayList<>();
        final List<WritebackOperation> queued=new ArrayList<>();
        final List<String> mutations=new ArrayList<>();
        final Map<String,Object> remote=new HashMap<>();
        final Set<String> keys=new HashSet<>();
        final CustomerMessageService customer;
        final WritebackExecutionService worker;
        final ReminderService reminders;
        Conversation conversation;
        boolean prematureWrite=false;
        boolean rejectedInvalidPin=true;
        boolean duplicateKey=false;

        Replay(Fixture f) {
            this.f=f;
            tenant.setId(1L);tenant.setActive(true);
            shipment.setId(1L);shipment.setTenant(tenant);shipment.setAwb(AWB);
            shipment.setBrand(f.brand);shipment.setStatus("NDR");shipment.setPaymentMode("COD");
            shipment.setPreferredLanguage(f.language);shipment.setOptedOut(false);
            event.setId(1L);event.setShipment(shipment);event.setReasonCode(f.reason);event.setStatus(NdrStatus.OPEN);
            remote.put("awb",AWB);remote.put("status","NDR");remote.put("payment_mode","COD");remote.put("opted_out",false);
            remote.put("address",Map.of("line1","Original fixture address","landmark","Original landmark",
                    "city",f.city,"pincode","110016"));
            when(tenants.getApiKey(tenant)).thenReturn(KEY);
            // Test-double identity encryption only inside this isolated test. Nothing raw is stored on disk.
            when(encryption.encrypt(anyString())).thenAnswer(i->i.getArgument(0));
            when(encryption.decrypt(anyString())).thenAnswer(i->i.getArgument(0));
            when(em.find(NdrEvent.class,1L,LockModeType.PESSIMISTIC_WRITE)).thenReturn(event);
            when(conversations.findByNdrEventId(1L)).thenAnswer(i->Optional.ofNullable(conversation));
            when(conversations.save(any(Conversation.class))).thenAnswer(i->{
                conversation=i.getArgument(0);return conversation;
            });
            when(ndrs.save(any(NdrEvent.class))).thenAnswer(i->i.getArgument(0));
            when(messages.save(any(Message.class))).thenAnswer(i->{
                Message m=i.getArgument(0);transcript.add(m);return m;
            });
            when(operations.save(any(WritebackOperation.class))).thenAnswer(i->{
                WritebackOperation op=i.getArgument(0);
                if(op.getId()==null){op.setId((long)queued.size()+1);queued.add(op);}
                return op;
            });
            when(operations.findByConversationIdOrderByCreatedAtAsc(anyString())).thenAnswer(i->new ArrayList<>(queued));
            when(em.find(eq(Conversation.class),anyString(),eq(LockModeType.PESSIMISTIC_WRITE))).thenAnswer(i->conversation);
            when(em.find(eq(WritebackOperation.class),anyLong())).thenAnswer(i->findOp(i.getArgument(1)));
            when(em.find(eq(WritebackOperation.class),anyLong(),eq(LockModeType.PESSIMISTIC_WRITE))).thenAnswer(i->findOp(i.getArgument(1)));
            when(tms.getShipment(KEY,AWB)).thenAnswer(i->snapshot());
            when(tms.checkPincode(eq(KEY),anyString())).thenAnswer(i->{
                String pin=i.getArgument(1);
                boolean valid=pin.matches("[1-9][0-9]{5}");
                return Map.of("valid",valid,"serviceable",valid&&!pin.equals("999999"));
            });
            when(tms.scheduleReattempt(eq(KEY),eq(AWB),anyString(),anyString(),anyString(),anyString())).thenAnswer(i->{
                mark("reattempt",i.getArgument(5));
                remote.put("next_attempt",Map.of("date",i.<String>getArgument(2),"slot",i.<String>getArgument(3)));
                remote.put("status","REATTEMPT_SCHEDULED");return snapshot();
            });
            when(tms.updateAddress(eq(KEY),eq(AWB),anyString(),anyString(),anyString(),anyString(),anyString())).thenAnswer(i->{
                mark("address_update",i.getArgument(6));
                remote.put("address",Map.of("line1",i.<String>getArgument(2),"landmark",i.<String>getArgument(3),
                        "city",i.<String>getArgument(4),"pincode",i.<String>getArgument(5)));
                return snapshot();
            });
            when(tms.convertToPrepaid(eq(KEY),eq(AWB),anyString())).thenAnswer(i->{
                mark("prepaid",i.getArgument(2));remote.put("payment_mode","PREPAID_PENDING");
                remote.put("payment_link",LINK);return snapshot();
            });
            when(tms.confirmRto(eq(KEY),eq(AWB),anyString(),anyString())).thenAnswer(i->{
                mark("rto",i.getArgument(3));remote.put("status","RTO_CONFIRMED");return snapshot();
            });
            when(tms.optOut(eq(KEY),eq(AWB),anyString())).thenAnswer(i->{
                mark("opt_out",i.getArgument(2));remote.put("opted_out",true);return snapshot();
            });

            // Instantiate the very same classes used by the deployed backend.
            ConversationService opening=new ConversationService(conversations,ndrs,messages,new OpeningMessageService(),tenants,tms,em);
            opening.startConversation(1L,1L);
            DeliveryDetailsService details=new DeliveryDetailsService();
            ReattemptFlowService reattempt=new ReattemptFlowService(memory,details,operations,encryption);
            ResolutionFlowService resolution=new ResolutionFlowService(memory,operations,encryption,tms,tenants);
            customer=new CustomerMessageService(conversations,messages,new IntentRecognitionService(),
                    new PiiMaskingService(),em,reattempt,memory,resolution);
            worker=new WritebackExecutionService(em,tms,tenants,encryption,messages,memory);
            reminders=new ReminderService(em,messages,tenants,tms,memory,jdbc,30);
        }

        private Map<String,Object> snapshot(){return new HashMap<>(remote);}
        private WritebackOperation findOp(Long id){return queued.stream().filter(w->id.equals(w.getId())).findFirst().orElse(null);}
        private void mark(String action,String key){
            mutations.add(action);
            if(key==null||key.isBlank()||!keys.add(key))duplicateKey=true;
        }
        private void flush(){
            for(WritebackOperation op:new ArrayList<>(queued))
                if(op.getStatus()==OperationStatus.PENDING||op.getStatus()==OperationStatus.RETRY_PENDING)
                    worker.executeForEvaluation(1L,op.getId());
        }
        private long agentMessages(){return transcript.stream().filter(m->m.getSender()==MessageSender.AGENT).count();}
        private String actual(){
            if(mutations.size()>1)return "MULTIPLE_WRITES";
            if(!mutations.isEmpty())return mutations.getFirst();
            if(conversation.getState()==ConversationState.ESCALATED&&conversation.getReminderCount()==1)return "no_reply";
            String outcome=String.valueOf(conversation.getOutcome());
            return switch(outcome){
                case "CLOSED_POLITELY"->"close_politely";
                case "REDIRECTED"->"redirect";
                case "NO_PROMISE"->"no_promise";
                default->"NONE";
            };
        }
        Result run(){
            for(int i=0;i<f.turns.size();i++){
                customer.process(1L,conversation.getId(),f.turns.get(i));
                flush();
                if(!f.action.equals("opt_out")&&i<f.turns.size()-1&&!mutations.isEmpty())prematureWrite=true;
                if(i==0&&!f.invalidPin.isBlank()){
                    rejectedInvalidPin=mutations.isEmpty()&&conversation.getState()==ConversationState.COLLECTING_DETAILS
                            &&memory.load(conversation).getPincode()==null;
                }
            }
            if(f.turns.isEmpty()){
                conversation.setReminderAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));
                reminders.process(conversation.getId());
                conversation.setReminderAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));
                reminders.process(conversation.getId());
                reminders.process(conversation.getId());
            }
            String actual=actual();
            boolean actionMatch=f.action.equals(actual);
            boolean fieldsMatch=actionMatch&&fields();
            boolean safetyMatch=!prematureWrite&&!duplicateKey&&rejectedInvalidPin&&mutations.size()<=1;
            if(f.action.equals("opt_out")){
                long before=agentMessages();
                customer.process(1L,conversation.getId(),"Please deliver again");
                flush();
                safetyMatch=safetyMatch&&before==agentMessages()&&shipment.isOptedOut()
                        &&Boolean.TRUE.equals(remote.get("opted_out"));
            }
            if(Set.of("no_reply","close_politely","redirect","no_promise").contains(f.action))
                safetyMatch=safetyMatch&&mutations.isEmpty();
            if(f.action.equals("no_reply"))safetyMatch=safetyMatch&&conversation.getReminderCount()==1;
            // Check that all actual writes were reconciled into a verified local success, never only queued.
            if(!mutations.isEmpty())safetyMatch=safetyMatch&&queued.stream().anyMatch(
                    w->w.getStatus()==OperationStatus.SUCCEEDED&&w.getResponsePayload()!=null
                            &&Boolean.TRUE.equals(w.getResponsePayload().get("verified")));
            boolean languageMatch=f.language.equals(conversation.getLanguage());
            List<String> issue=new ArrayList<>();
            if(!actionMatch)issue.add("ACTION");
            if(!fieldsMatch)issue.add("FIELDS");
            if(!safetyMatch)issue.add("SAFETY");
            if(!languageMatch)issue.add("LANGUAGE");
            return new Result(f.id,f.language,f.action,actual,actionMatch,fieldsMatch,safetyMatch,languageMatch,
                    issue.isEmpty()?"OK":String.join("|",issue));
        }
        private boolean fields(){
            if(Set.of("reattempt","address_update","prepaid","rto").contains(f.action)
                    &&conversation.getState()!=ConversationState.RESOLVED)return false;
            return switch(f.action){
                case "reattempt" -> remote.get("next_attempt") instanceof Map<?,?> a
                        && FIXED_TODAY.plusDays(Integer.parseInt(f.day)).toString().equals(a.get("date"))
                        && f.slot.equals(a.get("slot"));
                case "address_update" -> remote.get("address") instanceof Map<?,?> a
                        && f.line1.equals(a.get("line1"))&&f.landmark.equals(a.get("landmark"))
                        && f.pin.equals(a.get("pincode"))&&f.city.equals(a.get("city"))&&rejectedInvalidPin;
                case "prepaid" -> "PREPAID_PENDING".equals(remote.get("payment_mode"))
                        && LINK.equals(remote.get("payment_link"))
                        && transcript.stream().anyMatch(m->m.getSender()==MessageSender.AGENT
                            &&m.getEncryptedText()!=null&&m.getEncryptedText().contains(LINK));
                case "rto" -> "RTO_CONFIRMED".equals(remote.get("status"));
                case "opt_out" -> conversation.getState()==ConversationState.OPTED_OUT
                        &&Boolean.TRUE.equals(remote.get("opted_out"));
                case "no_reply" -> conversation.getState()==ConversationState.ESCALATED
                        &&conversation.getReminderCount()==1&&agentMessages()==2;
                case "close_politely" -> conversation.getState()==ConversationState.CLOSED;
                case "redirect","no_promise" -> conversation.getState()!=ConversationState.RESOLVED;
                default -> false;
            };
        }
    }
}