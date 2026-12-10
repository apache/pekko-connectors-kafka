/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * license agreements; and to You under the Apache License, version 2.0:
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * This file is part of the Apache Pekko project, which was derived from Akka.
 */

import Versions._
import com.github.sbt.junit.jupiter.sbt.Import.jupiterTestFramework
import com.github.sbt.JavaFormatterPlugin.autoImport.{ javafmtOnCompile, javafmtSortImports }
import com.lightbend.paradox.projectinfo.ParadoxProjectInfoPlugin.autoImport.projectInfoVersion
import com.typesafe.tools.mima.plugin.MimaKeys.mimaReportSignatureProblems
import org.scalafmt.sbt.ScalafmtPlugin.autoImport.scalafmtOnCompile
import sbt.{ Def, _ }
import sbt.Keys._
import org.mdedetrich.apache.sonatype.ApacheSonatypePlugin
import ApacheSonatypePlugin.autoImport.apacheSonatypeDisclaimerFile
import sbtdynver.DynVerPlugin
import sbtdynver.DynVerPlugin.autoImport.dynverSonatypeSnapshots

object ProjectSettings extends AutoPlugin {

  override val requires = ApacheSonatypePlugin && DynVerPlugin

  override def trigger = allRequirements

  val onLoadMessage: String = """
    |** Welcome to the Apache Pekko Kafka Connector! **
    |
    |The build has three main modules:
    |  core - the Kafka connector sources
    |  cluster-sharding - Apache Pekko Cluster External Sharding with the Apache Pekko Kafka Connector
    |  tests - tests, Docker based integration tests, code for the documentation
    |  testkit - framework for testing the connector
    |
    |Other modules:
    |  docs - the sources for generating https://pekko.apache.org/docs/pekko-connectors-kafka/current/
    |  benchmarks - compare direct Kafka API usage with Apache Pekko Kafka Connector
    |
    |Useful sbt tasks:
    |
    |  docs/previewSite
    |    builds Paradox and Scaladoc documentation, starts a webserver and
    |    opens a new browser window
    |
    |  verifyCodeFormat
    |    checks if all of the code is formatted according to the configuration
    |
    |  verifyDocs
    |    builds all of the docs
    |
    |  test
    |    runs all the tests
    |
    |  int-tests/test
    |    run integration tests backed by Docker containers
    |
    |  tests/testOnly -- -t "A consume-transform-produce cycle must complete in happy-path scenario"
    |    run a single test with an exact name (use -z for partial match)
    |
    |  benchmarks/testOnly *.PekkoConnectorsKafkaPlainConsumer
    |    run a single benchmark backed by Docker containers
          """.stripMargin

  private val stableRelease = """(\d+)\.(\d+)\.\d+""".r
  private val apacheBaseRepo = "repository.apache.org"
  private val isScala38OrLater = Def.setting(CrossVersion.partialVersion(scalaVersion.value).exists {
    case (3, minor) if minor >= 8 => true
    case _                        => false
  })

  lazy val commonSettings: Seq[Def.Setting[?]] = Def.settings(
    homepage := Some(url("https://pekko.apache.org/docs/pekko-connectors-kafka/current/")),
    releaseNotesURL := {
      val release = version.value
      if (isSnapshot.value) None
      else release match {
        case stableRelease(major, minor) =>
          val series = s"$major.$minor"
          Some(url(s"https://pekko.apache.org/docs/pekko-connectors-kafka/$series/release-notes/releases-$series.html"))
        case _ => None // Preview builds must not point to notes for a stable series.
      }
    },
    scmInfo := Some(ScmInfo(url("https://github.com/apache/pekko-connectors-kafka"),
      "git@github.com:apache/pekko-connectors-kafka.git")),
    developers += Developer(
      "pekko-connectors-kafka",
      "Apache Pekko Connectors Kafka Contributors",
      "dev@pekko.apache.org",
      url("https://github.com/apache/pekko-connectors-kafka/graphs/contributors")),
    startYear := Some(2022),
    description :=
      "Apache Pekko Kafka Connector is a Reactive Enterprise Integration library for Java and Scala, based on Reactive Streams and Apache Pekko.",
    crossScalaVersions := PublishedScalaVersions,
    scalaVersion := Scala213,
    crossVersion := CrossVersion.binary,
    javacOptions ++= Seq(
      "-Xlint:deprecation",
      "-Xlint:unchecked"),
    javacOptions := {
      val options = javacOptions.value
      if (isScala38OrLater.value) options.filterNot(_.startsWith("-Xlint")) ++ Seq("-nowarn", "-Xlint:none")
      else options
    },
    scalacOptions ++= Seq(
      "-encoding",
      "UTF-8", // yes, this is 2 args
      "-Wconf:cat=feature:w",
      "-Wconf:cat=deprecation:w",
      "-Wconf:cat=unchecked:w") ++ {
      if (insideCI.value && !Nightly && scalaVersion.value.startsWith("2.")) Seq("-Werror")
      else Seq.empty
    },
    scalacOptions ++= {
      if (scalaBinaryVersion.value == "3")
        Seq(
          "-release:17",
          "-Wconf:msg=Implicit parameters should be provided with a `using` clause:s",
          "-Wconf:msg=is deprecated for wildcard arguments of types:s",
          "-Wconf:msg=The trailing ` _` for eta-expansion is unnecessary:s",
          "-Wconf:msg=with as a type operator has been deprecated:s",
          "-Wconf:msg=Unreachable case except for null:s",
          "-Wconf:msg=is no longer supported for vararg splices:s",
          "-Wconf:msg=is not declared infix:s",
          "-Wconf:msg=auto insertion will be deprecated:s",
          "-Wconf:msg=Invalid message filter:s") ++
        (if (isScala38OrLater.value) Seq("-Wconf:any:s")
         else Seq.empty) ++
        (if (scalaVersion.value.startsWith("3.3."))
           Seq("-Yfuture-lazy-vals", "-Wconf:msg=bad option.*-Yfuture-lazy-vals:s")
         else Seq.empty)
      else Seq.empty
    },
    Compile / doc / scalacOptions := scalacOptions.value ++ Seq(
      "-Wconf:cat=scaladoc:i",
      "-doc-title",
      "Apache Pekko Kafka Connector",
      "-doc-version",
      version.value,
      "-sourcepath",
      (ThisBuild / baseDirectory).value.toString) ++
    (if (scalaVersion.value.startsWith("2.")) // annoying bug in scala 2.x scaladoc
       Seq("-skip-packages", "org.apache.pekko.pattern:scala")
     else Seq.empty) ++ Seq(
      "-doc-source-url", {
        val branch = if (isSnapshot.value) "main" else s"v${version.value}"
        s"https://github.com/apache/pekko-connectors-kafka/tree/${branch}€{FILE_PATH_EXT}#L€{FILE_LINE}"
      },
      "-doc-canonical-base-url",
      "https://pekko.apache.org/api/pekko-connectors-kafka/current/"),
    Compile / doc / scalacOptions -= "-Xfatal-warnings",
    // show full stack traces and test case durations
    testOptions += Tests.Argument(TestFrameworks.ScalaTest, "-oDF"),
    // https://github.com/maichler/sbt-jupiter-interface#framework-options
    // -a Show stack traces and exception class name for AssertionErrors.
    // -v Log "test run started" / "test started" / "test run finished" events on log level "info" instead of "debug".
    // -q Suppress stdout for successful tests.
    // -s Try to decode Scala names in stack traces and test names.
    testOptions += Tests.Argument(jupiterTestFramework, "-a", "-v", "-q", "-s"),
    scalafmtOnCompile := false,
    javafmtOnCompile := false,
    // SemanticDB must retain unused-import diagnostics for OrganizeImports.
    // Informational diagnostics also work when the normal build treats warnings as errors.
    scalacOptions ++= {
      if (!semanticdbEnabled.value) Nil
      else if (scalaBinaryVersion.value == "2.13")
        Seq("-Wunused:imports", "-Wconf:cat=unused-imports:i")
      else if (scalaBinaryVersion.value == "3")
        Seq("-Wunused:imports", "-Wconf:msg=unused import:i")
      else Nil
    },

    javafmtSortImports := false,
    ThisBuild / mimaReportSignatureProblems := true,
    projectInfoVersion := (if (isSnapshot.value) "snapshot" else version.value))

  override lazy val buildSettings = Seq(
    dynverSonatypeSnapshots := true)

  override def globalSettings =
    Seq(excludeLintKeys ++= Set(mimaReportSignatureProblems, projectInfoVersion))
}
