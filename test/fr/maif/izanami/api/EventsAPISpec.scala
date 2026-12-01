package fr.maif.izanami.api

import fr.maif.izanami.api.BaseAPISpec.TestApiKey
import fr.maif.izanami.api.BaseAPISpec.TestCondition
import fr.maif.izanami.api.BaseAPISpec.TestDateTimePeriod
import fr.maif.izanami.api.BaseAPISpec.TestDayPeriod
import fr.maif.izanami.api.BaseAPISpec.TestFeature
import fr.maif.izanami.api.BaseAPISpec.TestFeatureContext
import fr.maif.izanami.api.BaseAPISpec.TestFeaturePatch
import fr.maif.izanami.api.BaseAPISpec.TestHourPeriod
import fr.maif.izanami.api.BaseAPISpec.TestPercentageRule
import fr.maif.izanami.api.BaseAPISpec.TestProject
import fr.maif.izanami.api.BaseAPISpec.TestSituationBuilder
import fr.maif.izanami.api.BaseAPISpec.TestTenant
import fr.maif.izanami.api.BaseAPISpec.TestUserListRule
import fr.maif.izanami.events.{EventService, FeatureEvent}
import org.apache.pekko.http.scaladsl.model.sse.ServerSentEvent
import org.awaitility.Awaitility.await
import play.api.libs.json.JsArray
import play.api.libs.json.JsObject
import play.api.libs.json.JsString
import play.api.libs.json.Json

import java.time.*
import java.util.UUID
import scala.collection.mutable.ArrayBuffer
import scala.concurrent.duration.SECONDS
import scala.jdk.CollectionConverters.*

class EventsAPISpec extends BaseAPISpec {
  "Feature event decoding" should {
    "retain textual project IDs while accepting historical events without one" in {
      val base = Json.obj(
        "eventId" -> 1,
        "id" -> "flag-id",
        "project" -> "project",
        "tenant" -> "tenant",
        "user" -> "user",
        "origin" -> "NORMAL",
        "authentication" -> "IZANAMI",
        "feature" -> Json.obj("" -> Json.obj(
          "id" -> "flag-id",
          "name" -> "flag",
          "project" -> "project",
          "enabled" -> true,
          "resultType" -> "boolean",
          "conditions" -> Json.arr()
        ))
      )
      for (
        eventType <- Seq(
          "FEATURE_CREATED",
          "FEATURE_UPDATED",
          "FEATURE_DELETED"
        )
      ) {
        val event = base ++ Json.obj("type" -> eventType)
        val oldEvent = EventService.eventFormat.reads(event).asOpt.collect {
          case f: FeatureEvent => f
        }
        oldEvent.map(_.projectId) mustBe Some(None)
        val newEvent = EventService.eventFormat.reads(
          event ++ Json.obj("projectId" -> "custom-id")
        )
          .asOpt.collect { case f: FeatureEvent => f }
        newEvent.map(_.projectId) mustBe Some(Some("custom-id"))
      }
    }
  }

  for {
    batch <- Seq(false, true)
    conditions <- Seq(false, true)
  } {
    s"Feature transfer SSE (batch=$batch, conditions=$conditions)" should {
      "send the destination project ID for an explicitly selected feature" in {
        val situation = TestSituationBuilder()
          .loggedInWithAdminRights()
          .withTenants(TestTenant(
            "tenant"
          ).withAllRightsKey("key").withProjects(
            TestProject("source").withFeatureNames("flag"),
            TestProject("destination")
          )).build()
        val featureId = situation.findFeatureId("tenant", "source", "flag").get
        val destinationId = situation.findProjectId("tenant", "destination").get
        val events =
          new java.util.concurrent.ConcurrentLinkedQueue[ServerSentEvent]()
        if (batch) {
          situation.listenEventsWithBodyRequest(
            key = "key",
            features = Seq(featureId),
            projects = Seq.empty,
            consumer = event => { events.add(event); () },
            conditions = conditions
          )
        } else {
          situation.listenEvents(
            key = "key",
            features = Seq(featureId),
            projects = Seq.empty,
            consumer = event => { events.add(event); () },
            conditions = conditions
          )
        }

        situation.patchFeatures(
          "tenant",
          Seq(
            TestFeaturePatch(
              "replace",
              s"/$featureId/project",
              JsString("destination")
            )
          )
        ).status mustBe 204
        await atMost (10, SECONDS) until {
          events.asScala.exists(_.eventType.contains("FEATURE_UPDATED"))
        }
        val event = Json.parse(
          events.asScala.find(_.eventType.contains("FEATURE_UPDATED")).get.data
        )
        (event \ "id").as[String] mustBe featureId
        (event \ "payload" \ "project").as[String] mustBe "destination"
        (event \ "payload" \ "projectId").as[String] mustBe destinationId
        (event \ "payload" \ "conditions").toOption.isDefined mustBe conditions
      }
    }
  }

  for (batch <- Seq(false, true)) {
    s"Group targeting SSE (batch=$batch)" should {
      "evaluate groups in initial states refreshes and updates" in {
        val situation = TestSituationBuilder()
          .loggedInWithAdminRights()
          .withTenants(TestTenant(
            "tenant"
          ).withAllRightsKey("key").withProjects(
            TestProject("project").withFeatures(
              TestFeature(
                "flag",
                conditions = Set(TestCondition(
                  rule = TestUserListRule(Set.empty, Set("beta"))
                ))
              )
            )
          )).build()
        val id = situation.findFeatureId("tenant", "project", "flag").get
        val events =
          new java.util.concurrent.ConcurrentLinkedQueue[ServerSentEvent]()
        if (batch) {
          situation.listenEventsWithBodyRequest(
            key = "key",
            features = Seq(id),
            projects = Seq.empty,
            consumer = event => { events.add(event); () },
            groups = Seq("other,beta", "beta,support"),
            conditions = false,
            refreshInterval = Duration.ofSeconds(1)
          )
        } else {
          situation.listenEvents(
            key = "key",
            features = Seq(id),
            projects = Seq.empty,
            consumer = event => { events.add(event); () },
            groups = Seq("other,beta", "beta,support"),
            conditions = false,
            refreshInterval = Duration.ofSeconds(1)
          )
        }
        await atMost (10, SECONDS) until {
          events.asScala.count(_.eventType.contains("FEATURE_STATES")) >= 2
        }
        for (
          event <- events.asScala.filter(_.eventType.contains("FEATURE_STATES"))
        ) {
          (Json.parse(
            event.data
          ) \ "payload" \ id \ "active").as[Boolean] mustBe true
        }
        situation.updateFeatureByName(
          "tenant",
          "project",
          "flag",
          json =>
            json ++ Json.obj("conditions" -> Json.arr(
              Json.obj("rule" -> Json.obj("groups" -> Json.arr("support")))
            ))
        ).status mustBe 200
        await atMost (10, SECONDS) until {
          events.asScala.exists(_.eventType.contains("FEATURE_UPDATED"))
        }
        val updated =
          events.asScala.find(_.eventType.contains("FEATURE_UPDATED")).get
        (Json.parse(
          updated.data
        ) \ "payload" \ "active").as[Boolean] mustBe true
        (Json.parse(updated.data) \ "payload" \ "projectId").as[String] mustBe
          situation.findProjectId("tenant", "project").get
      }
    }
  }

  "event endpoint" should {
    "should send initial event" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatureNames("f1", "f2")
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEvents(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        }
      )

      await atMost (10, SECONDS) until {
        evts.toSeq.exists(e => e.eventType.get == "FEATURE_STATES")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_STATES")
      val f1Id = situation
        .findFeatureId(tenant = tenant, project = "project", feature = "f1")
        .get
      val maybeF1 = (Json.parse(evt.get.data) \ "payload" \ f1Id).as[JsObject]
      (maybeF1 \ "name").as[String] mustEqual "f1"
      (maybeF1 \ "active").as[Boolean] mustEqual true
      (maybeF1 \ "projectId").as[String] mustEqual situation.findProjectId(
        tenant,
        "project"
      ).get
      (maybeF1 \ "conditions" \ "" \ "enabled").as[Boolean] mustEqual true
    }

    "should send initial event without condition if requested" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatureNames("f1", "f2")
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEvents(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = false
      )

      await atMost (10, SECONDS) until {
        evts.toSeq.exists(e => e.eventType.get == "FEATURE_STATES")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_STATES")
      val f1Id = situation
        .findFeatureId(tenant = tenant, project = "project", feature = "f1")
        .get
      val maybeF1 = (Json.parse(evt.get.data) \ "payload" \ f1Id).as[JsObject]
      (maybeF1 \ "name").as[String] mustEqual "f1"
      (maybeF1 \ "active").as[Boolean] mustEqual true
      (maybeF1 \ "projectId").as[String] mustEqual situation.findProjectId(
        tenant,
        "project"
      ).get
      (maybeF1 \ "conditions").asOpt[JsObject] mustBe None
    }

    "should send initial event periodically if asked" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatureNames("f1", "f2")
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEvents(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        refreshInterval = Duration.ofSeconds(1L)
      )

      await atMost (10, SECONDS) until { evts.size >= 5 }

      evts
        .map(_.getEventType)
        .filter(_.isPresent)
        .map(_.get)
        .filter("FEATURE_STATES".equals(_))
        .toSeq
        .size must be > 2
    }

    "should send keepAlive events when nothing happens" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatureNames("f1", "f2")
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEvents(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        keepAliveInterval = Duration.ofSeconds(2)
      )

      await atMost (35, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get === "KEEP_ALIVE")
      }
    }

    "should send feature_created events when feature is created" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEvents(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      situation.createFeature(
        "f3",
        project = "project",
        tenant = tenant,
        enabled = false,
        conditions = Set(
          TestCondition(
            rule = TestUserListRule(users = Set("foo", "bar")),
            period = TestDateTimePeriod(
              begin = LocalDateTime.of(2020, 1, 1, 1, 0, 0),
              end = LocalDateTime.of(2120, 1, 1, 1, 0, 0),
              hourPeriods = Seq(
                TestHourPeriod(
                  startTime = LocalTime.of(9, 0, 0),
                  endTime = LocalTime.of(12, 0, 0)
                ),
                TestHourPeriod(
                  startTime = LocalTime.of(14, 0, 0),
                  endTime = LocalTime.of(18, 0, 0)
                )
              ),
              days =
                TestDayPeriod(days = Set(DayOfWeek.MONDAY, DayOfWeek.TUESDAY)),
              timezone = ZoneId.of("Europe/Paris")
            )
          ),
          TestCondition(
            rule = TestPercentageRule(percentage = 60)
          )
        )
      )
      await atMost (10, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get == "FEATURE_CREATED")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_CREATED").get
      val jsonData = Json.parse(evt.data)
      val jsonFeature = (jsonData \ "payload").as[JsObject]
      (jsonFeature \ "projectId").as[String] mustBe situation.findProjectId(
        tenant,
        "project"
      ).get
      (jsonFeature - "projectId").toString mustEqual """{"name":"f3","active":false,"project":"project","conditions":{"":{"enabled":false,"conditions":[{"period":{"begin":"2020-01-01T01:00:00Z","end":"2120-01-01T01:00:00Z","hourPeriods":[{"startTime":"09:00:00","endTime":"12:00:00"},{"startTime":"14:00:00","endTime":"18:00:00"}],"activationDays":{"days":["MONDAY","TUESDAY"]},"timezone":"Europe/Paris"},"rule":{"users":["foo","bar"]}},{"period":null,"rule":{"percentage":60}}],"resultType":"boolean"}}}"""
      val metadata = (jsonData \ "metadata").get
      (metadata \ "user").as[String] mustEqual "RESERVED_ADMIN_USER"
    }

    "should send feature_created events when feature is created without condition if not required" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEvents(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = false
      )

      situation.createFeature(
        "f3",
        project = "project",
        tenant = tenant,
        enabled = false,
        conditions = Set(
          TestCondition(
            rule = TestUserListRule(users = Set("foo", "bar")),
            period = TestDateTimePeriod(
              begin = LocalDateTime.of(2020, 1, 1, 1, 0, 0),
              end = LocalDateTime.of(2120, 1, 1, 1, 0, 0),
              hourPeriods = Seq(
                TestHourPeriod(
                  startTime = LocalTime.of(9, 0, 0),
                  endTime = LocalTime.of(12, 0, 0)
                ),
                TestHourPeriod(
                  startTime = LocalTime.of(14, 0, 0),
                  endTime = LocalTime.of(18, 0, 0)
                )
              ),
              days =
                TestDayPeriod(days = Set(DayOfWeek.MONDAY, DayOfWeek.TUESDAY)),
              timezone = ZoneId.of("Europe/Paris")
            )
          ),
          TestCondition(
            rule = TestPercentageRule(percentage = 60)
          )
        )
      )
      await atMost (10, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get == "FEATURE_CREATED")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_CREATED").get
      val jsonData = Json.parse(evt.data)
      val jsonFeature = (jsonData \ "payload").as[JsObject]
      (jsonFeature \ "projectId").as[String] mustBe situation.findProjectId(
        tenant,
        "project"
      ).get
      (jsonFeature - "projectId").toString mustEqual """{"name":"f3","active":false,"project":"project"}"""

    }

    "should send feature_updated event when feature is updated" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatures(TestFeature(name = "f1", enabled = true))
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEvents(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      val projectResult =
        situation.fetchProject(tenant = tenant, projectId = "project")
      val feature = (projectResult.json.get \ "features").get
        .as[JsArray]
        .head
        .get
        .as[JsObject]
      val id = (feature \ "id").as[String]

      situation.updateFeature(
        tenant = tenant,
        id = id,
        json = feature ++ Json.obj("enabled" -> false)
      )

      await atMost (10, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get == "FEATURE_UPDATED")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_UPDATED").get
      val jsonData = Json.parse(evt.data)
      val jsonFeature = (jsonData \ "payload" \ "conditions" \ "").get

      (jsonFeature \ "enabled").get.as[Boolean] mustBe false
      (jsonData \ "payload" \ "projectId").as[
        String
      ] mustBe situation.findProjectId(tenant, "project").get
    }

    "should send feature_updated event when an overload is defined" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withGlobalContext(TestFeatureContext(name = "prod"))
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatures(TestFeature(name = "f1", enabled = true))
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEvents(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      situation.changeFeatureStrategyForContext(
        tenant = tenant,
        project = "project",
        contextPath = "prod",
        feature = "f1",
        enabled = false
      )

      await atMost (10, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get == "FEATURE_UPDATED")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_UPDATED").get
      val jsonData = Json.parse(evt.data)
      val conditions = jsonData \ "payload" \ "conditions"

      (conditions \ "prod" \ "enabled").get.as[Boolean] mustBe false
      (conditions \ "" \ "enabled").get.as[Boolean] mustBe true
      (jsonData \ "payload" \ "projectId").as[
        String
      ] mustBe situation.findProjectId(tenant, "project").get
    }

    "should send feature_updated event when an overload is updated" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withGlobalContext(TestFeatureContext(name = "prod"))
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatures(TestFeature(name = "f1", enabled = true))
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEvents(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      situation.changeFeatureStrategyForContext(
        tenant = tenant,
        project = "project",
        contextPath = "prod",
        feature = "f1",
        enabled = false
      )

      situation.changeFeatureStrategyForContext(
        tenant = tenant,
        project = "project",
        contextPath = "prod",
        feature = "f1",
        enabled = true
      )

      await atMost (10, SECONDS) until {
        evts.count(s => s.eventType.get == "FEATURE_UPDATED") == 2
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_UPDATED").get
      val jsonData = Json.parse(evt.data)
      val conditions = jsonData \ "payload" \ "conditions"

      (conditions \ "prod" \ "enabled").get.as[Boolean] mustBe true
      (conditions \ "" \ "enabled").get.as[Boolean] mustBe true
    }

    "should send feature_updated event when an overload is deleted" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withGlobalContext(TestFeatureContext(name = "prod"))
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatures(TestFeature(name = "f1", enabled = true))
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEvents(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      situation.changeFeatureStrategyForContext(
        tenant = tenant,
        project = "project",
        contextPath = "prod",
        feature = "f1",
        enabled = false
      )

      situation.deleteFeatureOverload(
        tenant = tenant,
        project = "project",
        path = "prod",
        feature = "f1"
      )

      await atMost (10, SECONDS) until {
        evts.count(s => s.eventType.get == "FEATURE_UPDATED") == 2
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_UPDATED").get
      val jsonData = Json.parse(evt.data)
      val conditions = jsonData \ "payload" \ "conditions"

      (conditions \ "prod").toOption mustBe None
      (conditions \ "" \ "enabled").get.as[Boolean] mustBe true
    }

    "should send feature_deleted event when a feature is deleted" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withGlobalContext(TestFeatureContext(name = "prod"))
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatures(TestFeature(name = "f1", enabled = true))
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEvents(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      val fid = situation
        .findFeatureId(tenant = tenant, project = "project", feature = "f1")
        .get

      situation.deleteFeature(
        tenant = tenant,
        id = situation
          .findFeatureId(tenant = tenant, project = "project", feature = "f1")
          .get
      )

      await atMost (10, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get == "FEATURE_DELETED")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_DELETED")

      (Json.parse(evt.get.data) \ "payload").as[String] mustEqual fid
      (Json.parse(
        evt.get.data
      ) \ "details" \ "projectId").as[String] mustBe situation.findProjectId(
        tenant,
        "project"
      ).get

    }

    "should send feature_deleted events if project is deleted" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withGlobalContext(TestFeatureContext(name = "prod"))
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatures(TestFeature(name = "f1", enabled = true))
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEvents(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      situation.deleteProject(project = "project", tenant = tenant)
      await atMost (10, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get == "FEATURE_DELETED")
      }

      val f1Id = situation
        .findFeatureId(tenant = tenant, project = "project", feature = "f1")
        .get
      val evt = evts.findLast(s => s.eventType.get == "FEATURE_DELETED")
      (Json.parse(evt.get.data) \ "payload").as[String] mustEqual f1Id
      (Json.parse(
        evt.get.data
      ) \ "details" \ "projectId").as[String] mustBe situation.findProjectId(
        tenant,
        "project"
      ).get
    }
  }

  "event endpoint (with body payload)" should {
    "should send initial event" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatureNames("f1", "f2")
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEventsWithBodyRequest(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        }
      )

      await atMost (10, SECONDS) until {
        evts.toSeq.exists(e => e.eventType.get == "FEATURE_STATES")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_STATES")
      val f1Id = situation
        .findFeatureId(tenant = tenant, project = "project", feature = "f1")
        .get
      val maybeF1 = (Json.parse(evt.get.data) \ "payload" \ f1Id).as[JsObject]
      (maybeF1 \ "name").as[String] mustEqual "f1"
      (maybeF1 \ "active").as[Boolean] mustEqual true
      (maybeF1 \ "projectId").as[String] mustEqual situation.findProjectId(
        tenant,
        "project"
      ).get
      (maybeF1 \ "conditions" \ "" \ "enabled").as[Boolean] mustEqual true
    }

    "should send initial event without condition if requested" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatureNames("f1", "f2")
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEventsWithBodyRequest(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = false
      )

      await atMost (10, SECONDS) until {
        evts.toSeq.exists(e => e.eventType.get == "FEATURE_STATES")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_STATES")
      val f1Id = situation
        .findFeatureId(tenant = tenant, project = "project", feature = "f1")
        .get
      val maybeF1 = (Json.parse(evt.get.data) \ "payload" \ f1Id).as[JsObject]
      (maybeF1 \ "name").as[String] mustEqual "f1"
      (maybeF1 \ "active").as[Boolean] mustEqual true
      (maybeF1 \ "projectId").as[String] mustEqual situation.findProjectId(
        tenant,
        "project"
      ).get
      (maybeF1 \ "conditions").asOpt[JsObject] mustBe None
    }

    "should send initial event periodically if asked" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatureNames("f1", "f2")
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEventsWithBodyRequest(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        refreshInterval = Duration.ofSeconds(1L)
      )

      await atMost (10, SECONDS) until {
        evts.size >= 5
      }

      evts
        .map(_.getEventType)
        .filter(_.isPresent)
        .map(_.get)
        .filter("FEATURE_STATES".equals(_))
        .toSeq
        .size must be > 2
    }

    "should send keepAlive events when nothing happens" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatureNames("f1", "f2")
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEventsWithBodyRequest(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        keepAliveInterval = Duration.ofSeconds(2)
      )

      await atMost (35, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get === "KEEP_ALIVE")
      }
    }

    "should send feature_created events when feature is created" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEventsWithBodyRequest(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      situation.createFeature(
        "f3",
        project = "project",
        tenant = tenant,
        enabled = false,
        conditions = Set(
          TestCondition(
            rule = TestUserListRule(users = Set("foo", "bar")),
            period = TestDateTimePeriod(
              begin = LocalDateTime.of(2020, 1, 1, 1, 0, 0),
              end = LocalDateTime.of(2120, 1, 1, 1, 0, 0),
              hourPeriods = Seq(
                TestHourPeriod(
                  startTime = LocalTime.of(9, 0, 0),
                  endTime = LocalTime.of(12, 0, 0)
                ),
                TestHourPeriod(
                  startTime = LocalTime.of(14, 0, 0),
                  endTime = LocalTime.of(18, 0, 0)
                )
              ),
              days =
                TestDayPeriod(days = Set(DayOfWeek.MONDAY, DayOfWeek.TUESDAY)),
              timezone = ZoneId.of("Europe/Paris")
            )
          ),
          TestCondition(
            rule = TestPercentageRule(percentage = 60)
          )
        )
      )
      await atMost (10, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get == "FEATURE_CREATED")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_CREATED").get
      val jsonData = Json.parse(evt.data)
      val jsonFeature = (jsonData \ "payload").as[JsObject]
      (jsonFeature \ "projectId").as[String] mustBe situation.findProjectId(
        tenant,
        "project"
      ).get
      (jsonFeature - "projectId").toString mustEqual """{"name":"f3","active":false,"project":"project","conditions":{"":{"enabled":false,"conditions":[{"period":{"begin":"2020-01-01T01:00:00Z","end":"2120-01-01T01:00:00Z","hourPeriods":[{"startTime":"09:00:00","endTime":"12:00:00"},{"startTime":"14:00:00","endTime":"18:00:00"}],"activationDays":{"days":["MONDAY","TUESDAY"]},"timezone":"Europe/Paris"},"rule":{"users":["foo","bar"]}},{"period":null,"rule":{"percentage":60}}],"resultType":"boolean"}}}"""
      val metadata = (jsonData \ "metadata").get
      (metadata \ "user").as[String] mustEqual "RESERVED_ADMIN_USER"
    }

    "should send feature_created events when feature is created without condition if not required" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEventsWithBodyRequest(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = false
      )

      situation.createFeature(
        "f3",
        project = "project",
        tenant = tenant,
        enabled = false,
        conditions = Set(
          TestCondition(
            rule = TestUserListRule(users = Set("foo", "bar")),
            period = TestDateTimePeriod(
              begin = LocalDateTime.of(2020, 1, 1, 1, 0, 0),
              end = LocalDateTime.of(2120, 1, 1, 1, 0, 0),
              hourPeriods = Seq(
                TestHourPeriod(
                  startTime = LocalTime.of(9, 0, 0),
                  endTime = LocalTime.of(12, 0, 0)
                ),
                TestHourPeriod(
                  startTime = LocalTime.of(14, 0, 0),
                  endTime = LocalTime.of(18, 0, 0)
                )
              ),
              days =
                TestDayPeriod(days = Set(DayOfWeek.MONDAY, DayOfWeek.TUESDAY)),
              timezone = ZoneId.of("Europe/Paris")
            )
          ),
          TestCondition(
            rule = TestPercentageRule(percentage = 60)
          )
        )
      )
      await atMost (10, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get == "FEATURE_CREATED")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_CREATED").get
      val jsonData = Json.parse(evt.data)
      val jsonFeature = (jsonData \ "payload").as[JsObject]
      (jsonFeature \ "projectId").as[String] mustBe situation.findProjectId(
        tenant,
        "project"
      ).get
      (jsonFeature - "projectId").toString mustEqual """{"name":"f3","active":false,"project":"project"}"""

    }

    "should send feature_updated event when feature is updated" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatures(TestFeature(name = "f1", enabled = true))
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEventsWithBodyRequest(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      val projectResult =
        situation.fetchProject(tenant = tenant, projectId = "project")
      val feature = (projectResult.json.get \ "features").get
        .as[JsArray]
        .head
        .get
        .as[JsObject]
      val id = (feature \ "id").as[String]

      situation.updateFeature(
        tenant = tenant,
        id = id,
        json = feature ++ Json.obj("enabled" -> false)
      )

      await atMost (10, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get == "FEATURE_UPDATED")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_UPDATED").get
      val jsonData = Json.parse(evt.data)
      val jsonFeature = (jsonData \ "payload" \ "conditions" \ "").get

      (jsonFeature \ "enabled").get.as[Boolean] mustBe false
      (jsonData \ "payload" \ "projectId").as[
        String
      ] mustBe situation.findProjectId(tenant, "project").get
    }

    "should send feature_updated event when an overload is defined" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withGlobalContext(TestFeatureContext(name = "prod"))
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatures(TestFeature(name = "f1", enabled = true))
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEventsWithBodyRequest(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      situation.changeFeatureStrategyForContext(
        tenant = tenant,
        project = "project",
        contextPath = "prod",
        feature = "f1",
        enabled = false
      )

      await atMost (10, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get == "FEATURE_UPDATED")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_UPDATED").get
      val jsonData = Json.parse(evt.data)
      val conditions = jsonData \ "payload" \ "conditions"

      (conditions \ "prod" \ "enabled").get.as[Boolean] mustBe false
      (conditions \ "" \ "enabled").get.as[Boolean] mustBe true
      (jsonData \ "payload" \ "projectId").as[
        String
      ] mustBe situation.findProjectId(tenant, "project").get
    }

    "should send feature_updated event when an overload is updated" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withGlobalContext(TestFeatureContext(name = "prod"))
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatures(TestFeature(name = "f1", enabled = true))
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEventsWithBodyRequest(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      situation.changeFeatureStrategyForContext(
        tenant = tenant,
        project = "project",
        contextPath = "prod",
        feature = "f1",
        enabled = false
      )

      situation.changeFeatureStrategyForContext(
        tenant = tenant,
        project = "project",
        contextPath = "prod",
        feature = "f1",
        enabled = true
      )

      await atMost (10, SECONDS) until {
        evts.count(s => s.eventType.get == "FEATURE_UPDATED") == 2
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_UPDATED").get
      val jsonData = Json.parse(evt.data)
      val conditions = jsonData \ "payload" \ "conditions"

      (conditions \ "prod" \ "enabled").get.as[Boolean] mustBe true
      (conditions \ "" \ "enabled").get.as[Boolean] mustBe true
    }

    "should send feature_updated event when an overload is deleted" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withGlobalContext(TestFeatureContext(name = "prod"))
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatures(TestFeature(name = "f1", enabled = true))
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEventsWithBodyRequest(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      situation.changeFeatureStrategyForContext(
        tenant = tenant,
        project = "project",
        contextPath = "prod",
        feature = "f1",
        enabled = false
      )

      situation.deleteFeatureOverload(
        tenant = tenant,
        project = "project",
        path = "prod",
        feature = "f1"
      )

      await atMost (10, SECONDS) until {
        evts.count(s => s.eventType.get == "FEATURE_UPDATED") == 2
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_UPDATED").get
      val jsonData = Json.parse(evt.data)
      val conditions = jsonData \ "payload" \ "conditions"

      (conditions \ "prod").toOption mustBe None
      (conditions \ "" \ "enabled").get.as[Boolean] mustBe true
    }

    "should send feature_deleted event when a feature is deleted" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withGlobalContext(TestFeatureContext(name = "prod"))
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatures(TestFeature(name = "f1", enabled = true))
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEventsWithBodyRequest(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      val fid = situation
        .findFeatureId(tenant = tenant, project = "project", feature = "f1")
        .get

      situation.deleteFeature(
        tenant = tenant,
        id = situation
          .findFeatureId(tenant = tenant, project = "project", feature = "f1")
          .get
      )

      await atMost (10, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get == "FEATURE_DELETED")
      }

      val evt = evts.findLast(e => e.eventType.get == "FEATURE_DELETED")

      (Json.parse(evt.get.data) \ "payload").as[String] mustEqual fid
      (Json.parse(
        evt.get.data
      ) \ "details" \ "projectId").as[String] mustBe situation.findProjectId(
        tenant,
        "project"
      ).get

    }

    "should send feature_deleted events if project is deleted" in {
      val tenant = s"tenant${UUID.randomUUID().toString.replace("-", "")}"
      val situation = TestSituationBuilder()
        .loggedInWithAdminRights()
        .withTenants(
          TestTenant(tenant)
            .withGlobalContext(TestFeatureContext(name = "prod"))
            .withApiKeys(TestApiKey("mykey", enabled = true, admin = true))
            .withProjects(
              TestProject("project")
                .withFeatures(TestFeature(name = "f1", enabled = true))
            )
        )
        .build()

      val evts = ArrayBuffer[ServerSentEvent]()
      situation.listenEventsWithBodyRequest(
        key = "mykey",
        features = Seq(),
        projects = Seq(situation.findProjectId(tenant, "project").get),
        consumer = evt => {
          evts.addOne(evt);
        },
        conditions = true
      )

      situation.deleteProject(project = "project", tenant = tenant)
      await atMost (10, SECONDS) until {
        evts.toSeq.exists(s => s.eventType.get == "FEATURE_DELETED")
      }

      val f1Id = situation
        .findFeatureId(tenant = tenant, project = "project", feature = "f1")
        .get
      val evt = evts.findLast(s => s.eventType.get == "FEATURE_DELETED")
      (Json.parse(evt.get.data) \ "payload").as[String] mustEqual f1Id
      (Json.parse(
        evt.get.data
      ) \ "details" \ "projectId").as[String] mustBe situation.findProjectId(
        tenant,
        "project"
      ).get
    }
  }
}
