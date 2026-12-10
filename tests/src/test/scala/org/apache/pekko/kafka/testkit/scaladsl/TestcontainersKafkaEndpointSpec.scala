/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements. See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.pekko.kafka.testkit.scaladsl

import java.util.concurrent.ExecutionException

import org.apache.pekko
import pekko.kafka.testkit.internal.{ KafkaContainerCluster, PekkoConnectorsKafkaContainer }
import pekko.testkit.TestKit
import org.mockito.{ MockedConstruction, Mockito }
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec

class TestcontainersKafkaEndpointSpec extends AnyWordSpec with Matchers {
  private class Fixture extends KafkaSpec(-1) with TestcontainersKafkaPerClassLike

  private def withKafkaFixture(test: Fixture => Unit): Unit = {
    val fixture = new Fixture
    try test(fixture)
    finally {
      try fixture.stopCluster()
      finally TestKit.shutdownActorSystem(fixture.system)
    }
  }

  private def assertEndpointsUnavailable(fixture: Fixture): Unit = {
    intercept[IllegalArgumentException](fixture.bootstrapServers).getMessage should include("hasn't been started")
    intercept[IllegalArgumentException](fixture.kafkaPort).getMessage should include("hasn't been started")
  }

  private def assertFailedStart(fixture: Fixture): Unit = {
    assertEndpointsUnavailable(fixture)
    intercept[IllegalArgumentException](fixture.brokerContainers).getMessage should include("hasn't been started")
    intercept[IllegalArgumentException](fixture.zookeeperContainer).getMessage should include("hasn't been started")
    intercept[IllegalArgumentException](fixture.schemaRegistryContainer).getMessage should
    include("hasn't been started")
  }

  private def mockClusters(
      configure: (KafkaContainerCluster, Int) => Unit): MockedConstruction[KafkaContainerCluster] =
    Mockito.mockConstruction(
      classOf[KafkaContainerCluster],
      new MockedConstruction.MockInitializer[KafkaContainerCluster] {
        override def prepare(cluster: KafkaContainerCluster, context: MockedConstruction.Context): Unit =
          configure(cluster, context.getCount)
      })

  "Testcontainers Kafka endpoints" must {
    "keep container handles available to configuration without publishing endpoints after a failed setup" in {
      withKafkaFixture { fixture =>
        val failure = new IllegalStateException("test configuration failure")
        val settings = fixture.testcontainersSettings.withConfigureKafka { brokers =>
          brokers should not be empty
          (fixture.brokerContainers.head should be).theSameInstanceAs(brokers.head)
          throw failure
        }

        assertEndpointsUnavailable(fixture)
        (intercept[IllegalStateException](fixture.startCluster(settings)) should be).theSameInstanceAs(failure)
        assertFailedStart(fixture)
      }
    }

    "stop containers allocated before a configuration callback fails" in {
      withKafkaFixture { fixture =>
        val failure = new IllegalStateException("test configuration failure")
        val settings = fixture.testcontainersSettings.withConfigureKafka(_ => throw failure)
        val clusters = mockClusters { (cluster, _) =>
          val _ = Mockito.when(cluster.getBrokers).thenReturn(java.util.Collections.emptyList())
        }
        try {
          (intercept[IllegalStateException](fixture.startCluster(settings)) should be).theSameInstanceAs(failure)
          assertFailedStart(fixture)
          fixture.stopCluster()
          val failedCluster = clusters.constructed().get(0)
          Mockito.verify(failedCluster, Mockito.never()).start()
          Mockito.verify(failedCluster).stop()
        } finally clusters.close()
      }
    }

    "not stop the broker a second time after Java cluster startup has cleaned up" in {
      withKafkaFixture { fixture =>
        val failure = new IllegalStateException("test broker startup failure")
        val settings = fixture.testcontainersSettings
          .withKafkaImageTag("8.0.0")
          .withNumBrokers(1)
          .withInternalTopicsReplicationFactor(1)
          .withSchemaRegistry(false)
          .withContainerLogging(false)
        // Keep the Java cluster lifecycle real; intercept only the broker's Docker boundary.
        val brokers = Mockito.mockConstruction(
          classOf[PekkoConnectorsKafkaContainer],
          Mockito.withSettings().defaultAnswer(Mockito.RETURNS_SELF),
          new MockedConstruction.MockInitializer[PekkoConnectorsKafkaContainer] {
            override def prepare(broker: PekkoConnectorsKafkaContainer, context: MockedConstruction.Context): Unit =
              Mockito.doThrow(failure).when(broker).start()
          })
        try {
          val error = intercept[RuntimeException](fixture.startCluster(settings))
          error.getCause shouldBe a[ExecutionException]
          (error.getCause.getCause should be).theSameInstanceAs(failure)
          fixture.stopCluster()
          brokers.constructed().size() shouldBe 1
          val broker = brokers.constructed().get(0)
          Mockito.verify(broker).start()
          Mockito.verify(broker).stop()
          assertFailedStart(fixture)
        } finally brokers.close()
      }
    }

    "not return a stopped cluster's endpoint after a replacement fails to start" in {
      withKafkaFixture { fixture =>
        val endpoint = "kafka.local:19092"
        val replacementEndpoint = "replacement.local:29092"
        val failure = new IllegalStateException("test startup failure")
        val clusters = mockClusters { (cluster, count) =>
          Mockito.when(cluster.getBootstrapServers).thenReturn(if (count == 1) endpoint else replacementEndpoint)
          if (count == 2) {
            // Model KafkaContainerCluster.start stopping its own partially started containers.
            Mockito.doAnswer { _ =>
              cluster.stop()
              throw failure
            }.when(cluster).start()
          }
        }
        try {
          fixture.startCluster() shouldBe endpoint
          fixture.bootstrapServers shouldBe endpoint
          fixture.kafkaPort shouldBe 19092
          fixture.stopCluster()
          assertEndpointsUnavailable(fixture)

          (intercept[IllegalStateException](fixture.startCluster()) should be).theSameInstanceAs(failure)
          assertFailedStart(fixture)
          fixture.stopCluster()
          Mockito.verify(clusters.constructed().get(1)).stop()

          fixture.startCluster() shouldBe replacementEndpoint
          fixture.bootstrapServers shouldBe replacementEndpoint
          fixture.kafkaPort shouldBe 29092
        } finally clusters.close()
      }
    }

    "clean up an invalid endpoint without masking the original failure and allow a retry" in {
      withKafkaFixture { fixture =>
        val endpoint = "kafka.local:19092"
        val cleanupFailure = new IllegalStateException("test stop failure")
        val clusters = mockClusters { (cluster, count) =>
          if (count == 1) {
            Mockito.when(cluster.getBootstrapServers).thenReturn("kafka.local:not-a-port")
            Mockito.doThrow(cleanupFailure).when(cluster).stop()
          } else {
            val _ = Mockito.when(cluster.getBootstrapServers).thenReturn(endpoint)
          }
        }
        try {
          val error = intercept[NumberFormatException](fixture.startCluster())
          error.getSuppressed.toList shouldBe List(cleanupFailure)
          assertFailedStart(fixture)
          fixture.stopCluster()

          val failedCluster = clusters.constructed().get(0)
          Mockito.verify(failedCluster).start()
          Mockito.verify(failedCluster).stop()

          fixture.startCluster() shouldBe endpoint
          fixture.bootstrapServers shouldBe endpoint
          fixture.kafkaPort shouldBe 19092
        } finally clusters.close()
      }
    }
  }
}
