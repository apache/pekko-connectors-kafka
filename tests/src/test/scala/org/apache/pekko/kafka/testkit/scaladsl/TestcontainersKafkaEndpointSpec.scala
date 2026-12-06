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

import org.apache.pekko
import pekko.kafka.testkit.internal.KafkaContainerCluster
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
        assertEndpointsUnavailable(fixture)
      }
    }

    "not return a stopped cluster's endpoint after a replacement fails to start" in {
      withKafkaFixture { fixture =>
        val endpoint = "kafka.local:19092"
        val replacementEndpoint = "replacement.local:29092"
        val failure = new IllegalStateException("test startup failure")
        val clusters = Mockito.mockConstruction(classOf[KafkaContainerCluster],
          (cluster: KafkaContainerCluster, context: MockedConstruction.Context) => {
            Mockito.when(cluster.getBootstrapServers).thenReturn(
              if (context.getCount == 1) endpoint else replacementEndpoint)
            if (context.getCount == 2) Mockito.doThrow(failure).when(cluster).start()
          })
        try {
          fixture.startCluster() shouldBe endpoint
          fixture.bootstrapServers shouldBe endpoint
          fixture.kafkaPort shouldBe 19092
          fixture.stopCluster()
          assertEndpointsUnavailable(fixture)

          (intercept[IllegalStateException](fixture.startCluster()) should be).theSameInstanceAs(failure)
          assertEndpointsUnavailable(fixture)

          fixture.startCluster() shouldBe replacementEndpoint
          fixture.bootstrapServers shouldBe replacementEndpoint
          fixture.kafkaPort shouldBe 29092
        } finally clusters.close()
      }
    }
  }
}
