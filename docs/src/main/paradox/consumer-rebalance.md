---
project.description: React on Kafka rebalancing the partitions assigned to an Apache Pekko Connectors Kafka consumer.
---
<!--
  Licensed to the Apache Software Foundation (ASF) under one or more
  license agreements; and to You under the Apache License, version 2.0:

    https://www.apache.org/licenses/LICENSE-2.0

  This file is part of the Apache Pekko project, which was derived from Akka.
-->

# React on Partition Assignment

Apache Pekko Connectors Kafka allows to react to the Kafka broker's balancing of partitions within a consumer group in two ways:

1. callbacks to the @apidoc[PartitionAssignmentHandler]
1. messages to a @ref[rebalance listener actor](#listening-for-rebalance-events)

## Partition Assignment Handler

Kafka balances partitions between all consumers within a consumer group. When new consumers join or leave the group partitions are revoked from and assigned to those consumers.

@@@ note { title="API may change" }
This @apidoc[PartitionAssignmentHandler] API was introduced in Apache Pekko Connectors Kafka 2.0.0 and may still be subject to change.

Please give input on its usefulness in [Issue #985](https://github.com/akka/alpakka-kafka/issues/985).
@@@

Apache Pekko Connectors Kafka's @apidoc[PartitionAssignmentHandler] expects callbacks to be implemented, all are called with a set of @javadoc[TopicPartition](org.apache.kafka.common.TopicPartition)s and a reference to the @apidoc[RestrictedConsumer] which allows some access to the Kafka @javadoc[Consumer](org.apache.kafka.clients.consumer.Consumer) instance used internally by Apache Pekko Connectors Kafka.

1. `onRevoke` is called when the Kafka broker revokes partitions from this consumer
1. `onAssign` is called when the Kafka broker assigns partitions to this consumer
1. `onLost` is called when the consumer loses ownership without a normal revocation, for example after its session expires.
   The partitions may already belong to another consumer.
1. `onStop` is called when the Apache Pekko Connectors Kafka consumer source is about to stop

With a classic group using an eager assignor, consumers revoke all of their partitions before receiving new assignments.
With a classic cooperative assignor, a consumer keeps its other assignments and revokes only partitions it is losing.
The `consumer` group protocol also rebalances incrementally, but the broker runs the assignor.
See @ref[Partition assignment strategies](consumer.md#partition-assignment-strategies) for configuration and migration guidance.

The @apidoc[PartitionAssignmentHandler] is Apache Pekko Connectors Kafka's replacement of the Kafka client library's @javadoc[ConsumerRebalanceListener](org.apache.kafka.clients.consumer.ConsumerRebalanceListener).

@@@ warning

All methods on the @apidoc[PartitionAssignmentHandler] are called synchronously during Kafka's poll and rebalance logic. They block any other activity for that consumer.

If any of these methods take longer than the timeout configured in `pekko.kafka.consumer.partition-handler-warning` (default 5 seconds) a warning will be logged.

@@@

This example shows an implementation of the `PartitionAssignmentHandler` and how it is passed to the consumer via the `Subscription`.

Scala
: @@snip [snip](/tests/src/test/scala/docs/scaladsl/ConsumerExample.scala) { #partitionAssignmentHandler }

Java
: @@snip [snip](/java-tests/src/test/java/docs/javadsl/ConsumerExampleTest.java) { #partitionAssignmentHandler }


## Listening for rebalance events

You may set up an rebalance event listener actor that will be notified when your consumer will be assigned or revoked 
from consuming from specific topic partitions. Two kinds of messages will be sent to this listener actor:

* @apidoc[TopicPartitionsAssigned]
* @apidoc[TopicPartitionsRevoked]

You can use a typed @apidoc[org.apache.pekko.actor.typed.ActorRef] to implement your rebalance event listener by converting it into a classic actor ref.
See the example below and read the @extref[Coexistence](pekko:/typed/coexisting.html) page of the Apache Pekko Documentation for more details on Apache Pekko Classic and Typed interoperability.

Scala
: @@ snip [snip](/tests/src/test/scala/docs/scaladsl/ConsumerExample.scala) { #withTypedRebalanceListenerActor }

Java
: @@ snip [snip](/java-tests/src/test/java/docs/javadsl/ConsumerExampleTest.java) { #withTypedRebalanceListenerActor }

Or with Classic Actors

Scala
: @@ snip [snip](/tests/src/test/scala/docs/scaladsl/ConsumerExample.scala) { #withRebalanceListenerActor }

Java
: @@ snip [snip](/java-tests/src/test/java/docs/javadsl/ConsumerExampleTest.java) { #withRebalanceListenerActor }
