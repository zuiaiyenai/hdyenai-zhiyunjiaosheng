package com.a09.tts.coach;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
@ConditionalOnProperty(name="coach.reports.enabled", havingValue="true")
public class CoachReportWorker {
    private static final Logger log=LoggerFactory.getLogger(CoachReportWorker.class);
    private final CoachReportJobs jobs;
    private final RabbitTemplate rabbit;
    private final ObjectMapper json;
    private final CoachReviewGenerator generator;
    private final String queue;
    private final int delay;

    public CoachReportWorker(CoachReportJobs jobs,RabbitTemplate rabbit,ObjectMapper json,
            CoachReviewGenerator generator,
            @Value("${coach.reports.queue:fctts.coach.report}") String queue,@Value("${coach.reports.retry-seconds:65}") int delay) {
        this.jobs=jobs; this.rabbit=rabbit; this.json=json; this.queue=queue; this.delay=delay;
        this.generator=generator;
    }

    @Scheduled(fixedDelayString="${coach.reports.scan-ms:1000}")
    public void publish() {
        jobs.recoverExpired();
        for(int i=0;i<16;i++) {
            var d=jobs.nextDelivery();
            if(d==null) return;
            try {
                var confirmation=new CorrelationData(d.claim());
                var msg=MessageBuilder.withBody(d.payload().getBytes(StandardCharsets.UTF_8))
                        .setContentType("application/json").setMessageId(d.eventId()).setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
                rabbit.send("",queue,msg,confirmation);
                var ack=confirmation.getFuture().get(8,TimeUnit.SECONDS);
                if(!ack.isAck() || confirmation.getReturned()!=null) throw new IllegalStateException("unconfirmed route");
                jobs.confirm(d);
            } catch(Exception e) {
                jobs.defer(d);
                log.warn("Coach event delivery deferred: {}",e.getClass().getSimpleName());
                if(e instanceof InterruptedException) Thread.currentThread().interrupt();
                return;
            }
        }
    }

    @RabbitListener(queues="${coach.reports.queue:fctts.coach.report}",ackMode="MANUAL")
    public void consume(Message msg,Channel channel) throws IOException {
        long tag=msg.getMessageProperties().getDeliveryTag();
        String event,session;
        try {
            JsonNode body=json.readTree(msg.getBody());
            event=UUID.fromString(body.path("eventId").asText()).toString();
            session=UUID.fromString(body.path("sessionId").asText()).toString();
            if(!event.equals(msg.getMessageProperties().getMessageId())) throw new IllegalArgumentException();
        } catch(Exception invalid) { channel.basicReject(tag,false); return; }
        var claim=jobs.claim(event,session);
        boolean reject="FAILED".equals(claim.status()) || "INVALID".equals(claim.status());
        if("ACQUIRED".equals(claim.status())) {
            try { generator.generate(session,claim.id()); }
            catch(RuntimeException e) {
                log.warn("Coach report attempt failed: {}",e.getClass().getSimpleName());
                reject=jobs.failed(session,claim.id(),delay);
            }
        }
        if(reject) channel.basicReject(tag,false);
        else channel.basicAck(tag,false);
    }

}
