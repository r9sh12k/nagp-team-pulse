package com.teampulse.tools.router;

import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.sqs.SqsClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

/**
 * Delivers one event to every subscribed consumer exactly like production: services get an SQS message
 * in their ElasticMQ queue; Lambdas are invoked in-process with an {@link SQSEvent}, asynchronously (as
 * an event source mapping would), retrying failed items a few times to mimic redelivery.
 */
public class EventFanOut {

    private static final Logger log = LoggerFactory.getLogger(EventFanOut.class);
    private static final int LAMBDA_ATTEMPTS = 3;

    private final Routing routing;
    private final SqsClient sqs;
    private final ExecutorService executor;
    private final Map<String, RequestHandler<SQSEvent, SQSBatchResponse>> lambdas = new ConcurrentHashMap<>();
    private final Map<String, String> queueUrls = new ConcurrentHashMap<>();

    public EventFanOut(Routing routing, SqsClient sqs, ExecutorService executor) {
        this.routing = routing;
        this.sqs = sqs;
        this.executor = executor;
    }

    /** Creates the service queues in ElasticMQ (idempotent). */
    public void createQueues() {
        routing.consumers().values().stream().filter(c -> !c.isLambda()).forEach(c -> {
            String url = sqs.createQueue(r -> r.queueName(c.name())).queueUrl();
            queueUrls.put(c.name(), url);
            log.info("Queue ready: {}", c.name());
        });
    }

    /** Routes an EventBridge-shaped message to the consumers of its detail-type; returns how many matched. */
    public int deliver(String detailType, String message) {
        List<Routing.Consumer> subscribers = routing.subscribersOf(detailType);
        for (Routing.Consumer consumer : subscribers) {
            if (consumer.isLambda()) {
                executor.submit(() -> invokeLambda(consumer, message));
            } else {
                sqs.sendMessage(r -> r.queueUrl(queueUrls.get(consumer.name())).messageBody(message));
            }
        }
        return subscribers.size();
    }

    /** Delivers a scheduler tick straight to its target consumer. */
    public void deliverTo(String consumerName, String message) {
        Routing.Consumer consumer = routing.consumers().get(consumerName);
        if (consumer.isLambda()) {
            executor.submit(() -> invokeLambda(consumer, message));
        } else {
            sqs.sendMessage(r -> r.queueUrl(queueUrls.get(consumerName)).messageBody(message));
        }
    }

    private void invokeLambda(Routing.Consumer consumer, String body) {
        SQSEvent.SQSMessage message = new SQSEvent.SQSMessage();
        message.setMessageId(UUID.randomUUID().toString());
        message.setBody(body);
        SQSEvent event = new SQSEvent();
        event.setRecords(List.of(message));
        for (int attempt = 1; attempt <= LAMBDA_ATTEMPTS; attempt++) {
            try {
                SQSBatchResponse response = handler(consumer).handleRequest(event, null);
                if (response.getBatchItemFailures().isEmpty()) {
                    return;
                }
                log.warn("{} reported a failure (attempt {}/{})", consumer.name(), attempt, LAMBDA_ATTEMPTS);
            } catch (RuntimeException ex) {
                log.error("{} threw (attempt {}/{})", consumer.name(), attempt, LAMBDA_ATTEMPTS, ex);
            }
        }
        log.error("{} gave up on a message; in AWS it would now be in the DLQ", consumer.name());
    }

    @SuppressWarnings("unchecked")
    private RequestHandler<SQSEvent, SQSBatchResponse> handler(Routing.Consumer consumer) {
        return lambdas.computeIfAbsent(consumer.name(), name -> {
            String className = consumer.handler().split("::")[0];
            try {
                return (RequestHandler<SQSEvent, SQSBatchResponse>) Class.forName(className).getDeclaredConstructor()
                        .newInstance();
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException("Cannot instantiate Lambda handler " + className, ex);
            }
        });
    }
}
