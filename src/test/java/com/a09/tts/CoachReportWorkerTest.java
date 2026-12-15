package com.a09.tts;

import com.a09.tts.coach.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CoachReportWorkerTest {
    private final CoachReportJobs jobs=mock(CoachReportJobs.class);
    private final RabbitTemplate rabbit=mock(RabbitTemplate.class);
    private final CoachReviewGenerator generator=mock(CoachReviewGenerator.class);
    private final CoachReportWorker worker=new CoachReportWorker(jobs,rabbit,new ObjectMapper(),generator,"test.queue",1);

    @Test void confirmedButUnroutedStaysRetryable() {
        var delivery=new CoachReportJobs.Delivery("event","claim","{}");
        when(jobs.nextDelivery()).thenReturn(delivery);
        doAnswer(invocation->{
            CorrelationData c=invocation.getArgument(3);
            c.setReturned(new ReturnedMessage(invocation.getArgument(2),312,"NO_ROUTE","","test.queue"));
            c.getFuture().complete(new CorrelationData.Confirm(true,null));
            return null;
        }).when(rabbit).send(eq(""),eq("test.queue"),any(Message.class),any(CorrelationData.class));
        worker.publish();
        verify(jobs).defer(delivery);
        verify(jobs,never()).confirm(any());
    }

    @Test void completedDuplicateIsAcknowledgedWithoutGeneration() throws Exception {
        String session=UUID.randomUUID().toString(),event=UUID.randomUUID().toString();
        when(jobs.claim(event,session)).thenReturn(new CoachReportJobs.Claim("COMPLETED",null));
        Channel channel=mock(Channel.class);
        worker.consume(message(session,event),channel);
        verify(channel).basicAck(17,false);
        verifyNoInteractions(generator);
    }

    @Test void finalFailureRejectsForDeadLetterAfterUpdatingDatabase() throws Exception {
        String session=UUID.randomUUID().toString(),event=UUID.randomUUID().toString();
        when(jobs.claim(event,session)).thenReturn(new CoachReportJobs.Claim("ACQUIRED","attempt"));
        doThrow(new IllegalArgumentException()).when(generator).generate(session,"attempt");
        when(jobs.failed(session,"attempt",1)).thenReturn(true);
        Channel channel=mock(Channel.class);
        worker.consume(message(session,event),channel);
        var order=inOrder(jobs,channel);
        order.verify(jobs).failed(session,"attempt",1);
        order.verify(channel).basicReject(17,false);
    }
    private Message message(String sid,String event) {
        String json="{\"sessionId\":\""+sid+"\",\"eventId\":\""+event+"\"}";
        var msg=MessageBuilder.withBody(json.getBytes(StandardCharsets.UTF_8)).setMessageId(event).build();
        msg.getMessageProperties().setDeliveryTag(17);
        return msg;
    }
}
