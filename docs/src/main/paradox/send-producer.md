---
project.description: Produce messages to Apache Kafka topics with a Java or Scala future API.
---
<!--
  Licensed to the Apache Software Foundation (ASF) under one or more
  license agreements; and to You under the Apache License, version 2.0:

    https://www.apache.org/licenses/LICENSE-2.0

  This file is part of the Apache Pekko project, which was derived from Akka.
-->

# Send Producer

A producer publishes messages to Kafka topics. The message itself contains information about what topic and partition to publish to so you can publish to different topics with the same producer.

The Apache Pekko Connectors Kafka @apidoc[SendProducer] does not integrate with Apache Pekko Streams. Instead, it offers a wrapper of the Apache Kafka @javadoc[KafkaProducer](org.apache.kafka.clients.producer.KafkaProducer) to send data to Kafka topics in a per-element fashion with a @scala[`Future`-based]@java[`CompletionStage`-based] API.

It supports the same @ref[settings](producer.md#settings) as Apache Pekko Connectors @apidoc[Producer$] flows and sinks and supports @ref[service discovery](discovery.md).

Use `SendProducer.create` to make producer allocation explicit. Scala's `SendProducer.apply` and Java's constructor remain available.
By default, each call starts creating a new Kafka producer asynchronously. Reuse the wrapper for multiple sends, and call its asynchronous `close()` method when you are done.

To reuse an existing Kafka producer, supply it through @apidoc[ProducerSettings] with `withProducer`. The caller remains responsible for closing the supplied producer unless it calls `withCloseProducerOnStop(true)` after `withProducer`.
See @ref[Sharing the KafkaProducer instance](producer.md#sharing-the-kafkaproducer-instance) for details.

## Producing

The Send Producer offers methods for sending

* @javadoc[ProducerRecord](org.apache.kafka.clients.producer.ProducerRecord) with `send`
* @apidoc[ProducerMessage.Envelope] with `sendEnvelope` (similar to `Producer.flexiFlow`)

### ProducerRecord

Produce a @javadoc[ProducerRecord](org.apache.kafka.clients.producer.ProducerRecord) to a topic.

Scala
: @@ snip [snip](/tests/src/test/scala/docs/scaladsl/SendProducerSpec.scala) { #record }

Java
: @@ snip [snip](/java-tests/src/test/java/docs/javadsl/SendProducerTest.java) { #record }


### Envelope

The @apidoc[ProducerMessage.Envelope] can be used to send one record, or a list of of @javadoc[ProducerRecord](org.apache.kafka.clients.producer.ProducerRecord)s to produce a single or multiple messages to Kafka topics. The envelope can be used to pass through an arbitrary value which will be attached to the result.

Scala
: @@ snip [snip](/tests/src/test/scala/docs/scaladsl/SendProducerSpec.scala) { #multiMessage }

Java
: @@ snip [snip](/java-tests/src/test/java/docs/javadsl/SendProducerTest.java) { #multiMessage }

After successful sending, a @apidoc[ProducerMessage.Message] will return a @apidoc[org.apache.pekko.kafka.ProducerMessage.Result] element containing:

 1. the original input message,
 1. the record metadata (Kafka @javadoc[RecordMetadata](org.apache.kafka.clients.producer.RecordMetadata) API), and
 1. access to the `passThrough` within the message.

A @apidoc[ProducerMessage.MultiMessage] will return a @apidoc[org.apache.pekko.kafka.ProducerMessage.MultiResult] containing:

 1. a list of @apidoc[ProducerMessage.MultiResultPart] with
    1. the original input message,
    1. the record metadata (Kafka @javadoc[RecordMetadata](org.apache.kafka.clients.producer.RecordMetadata) API), and
 1. the `passThrough` data.
