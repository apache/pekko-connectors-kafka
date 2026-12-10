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

package org.apache.pekko.kafka.testkit.internal

import org.apache.pekko
import pekko.kafka.testkit.KafkaTestkitTestcontainersSettings
import pekko.kafka.testkit.scaladsl.KafkaSpec
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

import scala.jdk.CollectionConverters._
import scala.jdk.DurationConverters._
import scala.jdk.OptionConverters._
import scala.util.control.NonFatal

object TestcontainersKafka {
  trait Spec extends KafkaSpec {
    private var cluster: KafkaContainerCluster = null
    private var kafkaBootstrapServersInternal: String = null
    private var kafkaPortInternal: Int = -1

    private def requireAvailable(available: Boolean): Unit =
      require(available, "Testcontainers Kafka hasn't been started via `setUp`")

    private def requireStarted(): Unit = requireAvailable(kafkaPortInternal != -1)

    // Configuration hooks need the container handles before startup has assigned the broker endpoints.
    private def requireContainersAllocated(): Unit = requireAvailable(cluster != null)

    /**
     * Override this to change default settings for starting the Kafka testcontainers cluster.
     */
    val testcontainersSettings: KafkaTestkitTestcontainersSettings = KafkaTestkitTestcontainersSettings(system)

    override def kafkaPort: Int = {
      requireStarted()
      // it's possible there's more than 1 broker, provide the port of the first broker
      kafkaPortInternal
    }

    def bootstrapServers: String = {
      requireStarted()
      kafkaBootstrapServersInternal
    }

    def brokerContainers: Vector[PekkoConnectorsKafkaContainer] = {
      requireContainersAllocated()
      cluster.getBrokers.asScala.toVector
    }

    def zookeeperContainer: Option[GenericContainer[?]] = {
      requireContainersAllocated()
      cluster.getZooKeeper.toScala
    }

    def schemaRegistryContainer: Option[SchemaRegistryContainer] = {
      requireContainersAllocated()
      cluster.getSchemaRegistry.toScala
    }

    def getSchemaRegistryUrl: String = configuredSchemaRegistryUrl

    def startCluster(): String = startCluster(testcontainersSettings)

    def startCluster(settings: KafkaTestkitTestcontainersSettings): String = {
      import settings._
      // check if already initialized
      if (kafkaPortInternal == -1) {
        val startingCluster = new KafkaContainerCluster(
          DockerImageName.parse(settings.zooKeeperImage).withTag(settings.zooKeeperImageTag),
          DockerImageName.parse(settings.kafkaImage).withTag(settings.kafkaImageTag),
          DockerImageName.parse(settings.schemaRegistryImage).withTag(settings.schemaRegistryImageTag),
          numBrokers,
          internalTopicsReplicationFactor,
          settings.useSchemaRegistry,
          settings.containerLogging,
          settings.clusterStartTimeout.toJava,
          settings.readinessCheckTimeout.toJava)
        cluster = startingCluster
        var stopOnFailure = true
        try {
          configureKafka(brokerContainers)
          configureKafkaConsumer.accept(brokerContainers.asJavaCollection)
          zookeeperContainer match {
            case Some(container) =>
              configureZooKeeper(container)
              configureZooKeeperConsumer.accept(container)
            case _ =>
          }
          schemaRegistryContainer match {
            case Some(container) => configureSchemaRegistry(container)
            case _               =>
          }
          log.info("Starting Kafka cluster with settings: {}", settings)
          // KafkaContainerCluster.start handles cleanup for exceptions raised during startup.
          stopOnFailure = false
          startingCluster.start()
          stopOnFailure = true
          val bootstrapServers = startingCluster.getBootstrapServers
          val port = bootstrapServers.substring(bootstrapServers.lastIndexOf(":") + 1).toInt
          kafkaBootstrapServersInternal = bootstrapServers
          kafkaPortInternal = port
        } catch {
          case failure: Throwable =>
            cluster = null
            kafkaBootstrapServersInternal = null
            kafkaPortInternal = -1
            if (stopOnFailure && NonFatal(failure)) {
              try startingCluster.stop()
              catch {
                case NonFatal(cleanupFailure) =>
                  if (cleanupFailure ne failure) failure.addSuppressed(cleanupFailure)
              }
            }
            throw failure
        }
      }
      kafkaBootstrapServersInternal
    }

    def stopCluster(): Unit =
      if (kafkaPortInternal != -1) {
        cluster.stop()
        kafkaPortInternal = -1
        cluster = null
      }

    def startKafka(): Unit = cluster.startKafka()

    def stopKafka(): Unit = cluster.stopKafka()

    def schemaRegistryUrl: String = configuredSchemaRegistryUrl

    private def configuredSchemaRegistryUrl: String =
      schemaRegistryContainer
        .map(_.getSchemaRegistryUrl)
        .getOrElse(
          throw new RuntimeException("Did you enable schema registry in your KafkaTestkitTestcontainersSettings?"))
  }

  // the test base type used for Singleton cannot reference ScalaTest types so that it's compatible with JUnit-only test projects
  // see https://github.com/akka/alpakka-kafka/issues/1327
  private class SpecBase extends KafkaSpec(-1) with Spec

  val Singleton: Spec = new SpecBase
}
