/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * license agreements; and to You under the Apache License, version 2.0:
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * This file is part of the Apache Pekko project, which was derived from Akka.
 */

/*
 * Copyright (C) 2014 - 2016 Softwaremill <https://softwaremill.com>
 * Copyright (C) 2016 - 2020 Lightbend Inc. <https://www.lightbend.com>
 */

package docs.javadsl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.stream.IntStream;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.pekko.Done;
// #testkit
import org.apache.pekko.actor.ActorSystem;
// #testkit
import org.apache.pekko.kafka.AutoSubscription;
import org.apache.pekko.kafka.ManualSubscription;
import org.apache.pekko.kafka.ProducerMessage;
import org.apache.pekko.kafka.Subscriptions;
import org.apache.pekko.kafka.javadsl.Consumer;
import org.apache.pekko.kafka.javadsl.Producer;
// #testkit
import org.apache.pekko.kafka.testkit.TestcontainersKafkaTest;
// #testkit
import org.apache.pekko.kafka.tests.javadsl.LogCapturingExtension;
import org.apache.pekko.stream.javadsl.Sink;
import org.apache.pekko.stream.javadsl.Source;
// #testkit
import org.apache.pekko.testkit.javadsl.TestKit;
import org.junit.jupiter.api.AfterAll;
// #testkit
import org.junit.jupiter.api.Test;
// #testkit
import org.junit.jupiter.api.TestInstance;
// #testkit
import org.junit.jupiter.api.extension.ExtendWith;

// #testkit
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
// #testkit
@SuppressWarnings("unchecked")
@ExtendWith(LogCapturingExtension.class)
// #testkit
class AssignmentTest extends TestcontainersKafkaTest {

  private static final ActorSystem sys = ActorSystem.create("AssignmentTest");

  AssignmentTest() {
    super(sys);
  }

  // #testkit

  @Test
  void mustConsumeFromTheSpecifiedSingleTopic() throws Exception {
    final String topic = createTopic();
    final String group = createGroupId();
    final Integer totalMessages = 100;
    final CompletionStage<Done> producerCompletion =
        Source.range(1, totalMessages)
            .map(msg -> new ProducerRecord<>(topic, 0, DefaultKey(), msg.toString()))
            .runWith(Producer.plainSink(producerDefaults()), sys);

    resultOf(producerCompletion);

    // #single-topic
    final AutoSubscription subscription = Subscriptions.topics(topic);
    final Source<ConsumerRecord<String, String>, Consumer.Control> consumer =
        Consumer.plainSource(consumerDefaults().withGroupId(group), subscription);
    // #single-topic

    final Integer receivedMessages =
        resultOf(
                consumer
                    .takeWhile(m -> Integer.valueOf(m.value()) < totalMessages, true)
                    .runWith(Sink.seq(), sys))
            .size();

    assertEquals(totalMessages, receivedMessages);
  }

  @Test
  void mustConsumeFromTheSpecifiedTopicPattern() throws Exception {
    final List<String> topics = List.of(createTopic(9001), createTopic(9002));
    final String group = createGroupId();
    final Integer totalMessages = 100;
    final CompletionStage<Done> producerCompletion =
        Source.range(1, totalMessages)
            .map(
                msg ->
                    ProducerMessage.multi(
                        topics.stream()
                            .map(t -> new ProducerRecord<>(t, 0, DefaultKey(), msg.toString()))
                            .toList()))
            .via(Producer.flexiFlow(producerDefaults()))
            .runWith(Sink.ignore(), sys);

    resultOf(producerCompletion);

    // #topic-pattern
    final String pattern = "topic-900[1|2]-[0-9]+";
    final AutoSubscription subscription = Subscriptions.topicPattern(pattern);
    final Source<ConsumerRecord<String, String>, Consumer.Control> consumer =
        Consumer.plainSource(consumerDefaults().withGroupId(group), subscription);
    // #topic-pattern

    int expectedTotal = totalMessages * topics.size();
    final Integer receivedMessages =
        resultOf(consumer.take(expectedTotal).runWith(Sink.seq(), sys)).size();

    assertEquals(expectedTotal, (int) receivedMessages);
  }

  @Test
  void mustConsumeFromTheSpecifiedPartition() throws Exception {
    final String topic = createTopic(2, 2);
    final Integer totalMessages = 100;
    final CompletionStage<Done> producerCompletion =
        Source.range(1, totalMessages)
            .map(
                msg -> {
                  final Integer partition = msg % 2;
                  return new ProducerRecord<>(topic, partition, DefaultKey(), msg.toString());
                })
            .runWith(Producer.plainSink(producerDefaults()), sys);

    resultOf(producerCompletion);

    // #assingment-single-partition
    final Integer partition = 0;
    final ManualSubscription subscription =
        Subscriptions.assignment(new TopicPartition(topic, partition));
    final Source<ConsumerRecord<String, String>, Consumer.Control> consumer =
        Consumer.plainSource(consumerDefaults(), subscription);
    // #assingment-single-partition

    final CompletionStage<List<Integer>> consumerCompletion =
        consumer
            .take(totalMessages / 2)
            .map(msg -> Integer.valueOf(msg.value()))
            .runWith(Sink.seq(), sys);
    final List<Integer> messages = resultOf(consumerCompletion);
    messages.forEach(m -> assertEquals(0, m % 2));
  }

  @Test
  void mustConsumeFromTheSpecifiedPartitionAndOffset() throws Exception {
    final String topic = createTopic(3);
    final Integer totalMessages = 100;
    final CompletionStage<Done> producerCompletion =
        Source.range(1, totalMessages)
            .map(msg -> new ProducerRecord<>(topic, 0, DefaultKey(), msg.toString()))
            .runWith(Producer.plainSink(producerDefaults()), sys);

    resultOf(producerCompletion);

    // #assingment-single-partition-offset
    final Integer partition = 0;
    final long offset = totalMessages / 2;
    final ManualSubscription subscription =
        Subscriptions.assignmentWithOffset(new TopicPartition(topic, partition), offset);
    final Source<ConsumerRecord<String, String>, Consumer.Control> consumer =
        Consumer.plainSource(consumerDefaults(), subscription);
    // #assingment-single-partition-offset

    final CompletionStage<List<Long>> consumerCompletion =
        consumer.take(totalMessages / 2).map(ConsumerRecord::offset).runWith(Sink.seq(), sys);
    final List<Long> messages = resultOf(consumerCompletion);
    IntStream.range(0, (int) offset).forEach(idx -> assertEquals(idx, messages.get(idx) - offset));
  }

  @Test
  void mustConsumeFromTheSpecifiedPartitionAndTimestamp() throws Exception {
    final String topic = createTopic(4);
    final Integer totalMessages = 100;
    final CompletionStage<Done> producerCompletion =
        Source.range(1, totalMessages)
            .map(
                msg ->
                    new ProducerRecord<>(
                        topic, 0, System.currentTimeMillis(), DefaultKey(), msg.toString()))
            .runWith(Producer.plainSink(producerDefaults()), sys);

    resultOf(producerCompletion);

    // #assingment-single-partition-timestamp
    final Integer partition = 0;
    final Long now = System.currentTimeMillis();
    final Long messagesSince = now - 5000;
    final ManualSubscription subscription =
        Subscriptions.assignmentOffsetsForTimes(
            new TopicPartition(topic, partition), messagesSince);
    final Source<ConsumerRecord<String, String>, Consumer.Control> consumer =
        Consumer.plainSource(consumerDefaults(), subscription);
    // #assingment-single-partition-timestamp

    final CompletionStage<List<Long>> consumerCompletion =
        consumer
            .takeWhile(m -> Integer.valueOf(m.value()) < totalMessages, true)
            .map(ConsumerRecord::timestamp)
            .runWith(Sink.seq(), sys);
    final long oldMessages =
        resultOf(consumerCompletion).stream().map(t -> t - now).filter(t -> t > 5000).count();
    assertEquals(0, oldMessages);
  }

  // #testkit
  @AfterAll
  void afterClass() {
    TestKit.shutdownActorSystem(sys);
  }
}
// #testkit
