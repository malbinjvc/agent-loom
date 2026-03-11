package com.agentloom

import cats.effect.IO
import cats.effect.Ref
import com.agentloom.clients.MockClaudeClient
import com.agentloom.codecs.Codecs.given
import com.agentloom.models.*
import com.agentloom.routes.Routes
import com.agentloom.services.*
import io.circe.*
import io.circe.parser.*
import io.circe.syntax.*
import munit.CatsEffectSuite
import org.http4s.*
import org.http4s.circe.*
import org.http4s.circe.CirceEntityEncoder.circeEntityEncoder
import org.http4s.dsl.io.*
import org.http4s.implicits.*
import org.http4s.server.Router

final case class Services(
    agentService: AgentService,
    workflowService: WorkflowService,
    executionService: ExecutionService,
    analysisService: AnalysisService
)

class AgentLoomSuite extends CatsEffectSuite:

  private def makeServices: IO[Services] =
    for
      agentsRef <- Ref.of[IO, Map[String, Agent]](Map.empty)
      workflowsRef <- Ref.of[IO, Map[String, Workflow]](Map.empty)
      logsRef <- Ref.of[IO, Map[String, List[ExecutionLog]]](Map.empty)
    yield
      val agentService = AgentService.make(agentsRef)
      val workflowService = WorkflowService.make(workflowsRef)
      val executionService = ExecutionService.make(logsRef, workflowService, agentService)
      val claudeClient = MockClaudeClient.make
      val analysisService = AnalysisService.make(workflowService, agentService, claudeClient)
      Services(agentService, workflowService, executionService, analysisService)

  private def makeApp: IO[HttpApp[IO]] =
    makeServices.map { s =>
      Router("/" -> Routes.allRoutes(s.agentService, s.workflowService, s.executionService, s.analysisService)).orNotFound
    }

  // --- Agent Service Tests ---

  test("AgentService - create and retrieve agent") {
    for
      ref <- Ref.of[IO, Map[String, Agent]](Map.empty)
      service = AgentService.make(ref)
      agent <- service.create(CreateAgentRequest("TestAgent", "A test agent", List("code", "review")))
      retrieved <- service.get(agent.id)
    yield
      assertEquals(agent.name, "TestAgent")
      assertEquals(agent.capabilities, List("code", "review"))
      assertEquals(retrieved, Some(agent))
  }

  test("AgentService - list agents") {
    for
      ref <- Ref.of[IO, Map[String, Agent]](Map.empty)
      service = AgentService.make(ref)
      _ <- service.create(CreateAgentRequest("Agent1", "First", List("a")))
      _ <- service.create(CreateAgentRequest("Agent2", "Second", List("b")))
      agents <- service.list
    yield assertEquals(agents.size, 2)
  }

  test("AgentService - delete agent") {
    for
      ref <- Ref.of[IO, Map[String, Agent]](Map.empty)
      service = AgentService.make(ref)
      agent <- service.create(CreateAgentRequest("ToDelete", "Will be deleted", Nil))
      deleted <- service.delete(agent.id)
      retrieved <- service.get(agent.id)
      count <- service.count
    yield
      assert(deleted)
      assertEquals(retrieved, None)
      assertEquals(count, 0)
  }

  test("AgentService - delete non-existent agent returns false") {
    for
      ref <- Ref.of[IO, Map[String, Agent]](Map.empty)
      service = AgentService.make(ref)
      deleted <- service.delete("nonexistent")
    yield assert(!deleted)
  }

  // --- Workflow Service Tests ---

  test("WorkflowService - create workflow with valid DAG") {
    for
      ref <- Ref.of[IO, Map[String, Workflow]](Map.empty)
      service = WorkflowService.make(ref)
      result <- service.create(CreateWorkflowRequest(
        "TestWorkflow",
        List(
          CreateNodeRequest("agent-1", Nil),
          CreateNodeRequest("agent-2", List("node-0")),
          CreateNodeRequest("agent-3", List("node-0", "node-1"))
        )
      ))
    yield
      assert(result.isRight)
      val wf = result.toOption.get
      assertEquals(wf.name, "TestWorkflow")
      assertEquals(wf.nodes.size, 3)
      assertEquals(wf.status, WorkflowStatus.Draft)
  }

  test("WorkflowService - reject workflow with cycle") {
    for
      ref <- Ref.of[IO, Map[String, Workflow]](Map.empty)
      service = WorkflowService.make(ref)
      result <- service.create(CreateWorkflowRequest(
        "CyclicWorkflow",
        List(
          CreateNodeRequest("agent-1", List("node-1")),
          CreateNodeRequest("agent-2", List("node-0"))
        )
      ))
    yield
      assert(result.isLeft)
      assert(result.left.toOption.get.contains("Cycle detected"))
  }

  test("WorkflowService - topological sort produces correct order") {
    for
      ref <- Ref.of[IO, Map[String, Workflow]](Map.empty)
    yield
      val service = WorkflowService.make(ref)
      val nodes = List(
        WorkflowNode("c", "a3", List("a", "b"), NodeStatus.Pending),
        WorkflowNode("a", "a1", Nil, NodeStatus.Pending),
        WorkflowNode("b", "a2", List("a"), NodeStatus.Pending)
      )
      val sorted = service.topologicalSort(nodes)
      assert(sorted.isRight)
      val ids = sorted.toOption.get.map(_.id)
      assert(ids.indexOf("a") < ids.indexOf("b"))
      assert(ids.indexOf("a") < ids.indexOf("c"))
      assert(ids.indexOf("b") < ids.indexOf("c"))
  }

  test("WorkflowService - list and count workflows") {
    for
      ref <- Ref.of[IO, Map[String, Workflow]](Map.empty)
      service = WorkflowService.make(ref)
      _ <- service.create(CreateWorkflowRequest("WF1", List(CreateNodeRequest("a1", Nil))))
      _ <- service.create(CreateWorkflowRequest("WF2", List(CreateNodeRequest("a2", Nil))))
      wfs <- service.list
      count <- service.count
    yield
      assertEquals(wfs.size, 2)
      assertEquals(count, 2)
  }

  // --- Execution Service Tests ---

  test("ExecutionService - execute workflow successfully") {
    makeServices.flatMap { s =>
      for
        agent <- s.agentService.create(CreateAgentRequest("Coder", "Codes stuff", List("code")))
        wfResult <- s.workflowService.create(CreateWorkflowRequest(
          "ExecTest",
          List(
            CreateNodeRequest(agent.id, Nil),
            CreateNodeRequest(agent.id, List("node-0"))
          )
        ))
        wf = wfResult.toOption.get
        execResult <- s.executionService.execute(wf.id)
      yield
        assert(execResult.isRight)
        val executed = execResult.toOption.get
        assertEquals(executed.status, WorkflowStatus.Completed)
        assert(executed.nodes.forall(_.status == NodeStatus.Completed))
    }
  }

  test("ExecutionService - get execution logs after execution") {
    makeServices.flatMap { s =>
      for
        agent <- s.agentService.create(CreateAgentRequest("Logger", "Logs stuff", List("log")))
        wfResult <- s.workflowService.create(CreateWorkflowRequest(
          "LogTest",
          List(CreateNodeRequest(agent.id, Nil))
        ))
        wf = wfResult.toOption.get
        _ <- s.executionService.execute(wf.id)
        logs <- s.executionService.getLogs(wf.id)
      yield
        assertEquals(logs.size, 1)
        assertEquals(logs.head.nodeId, "node-0")
        assertEquals(logs.head.status, NodeStatus.Completed)
    }
  }

  test("ExecutionService - execute non-existent workflow returns error") {
    makeServices.flatMap { s =>
      s.executionService.execute("nonexistent").map { result =>
        assert(result.isLeft)
        assertEquals(result.left.toOption.get, "Workflow not found")
      }
    }
  }

  // --- Analysis Service Tests ---

  test("AnalysisService - analyze workflow returns results") {
    makeServices.flatMap { s =>
      for
        agent <- s.agentService.create(CreateAgentRequest("Analyzer", "Analyzes", List("analyze")))
        wfResult <- s.workflowService.create(CreateWorkflowRequest(
          "AnalyzeTest",
          List(
            CreateNodeRequest(agent.id, Nil),
            CreateNodeRequest(agent.id, List("node-0"))
          )
        ))
        wf = wfResult.toOption.get
        result <- s.analysisService.analyze(wf.id)
      yield
        assert(result.isRight)
        val analysis = result.toOption.get
        assertEquals(analysis.workflowId, wf.id)
        assert(analysis.suggestions.nonEmpty)
        assert(analysis.summary.contains("AnalyzeTest"))
    }
  }

  test("AnalysisService - analyze non-existent workflow returns error") {
    makeServices.flatMap { s =>
      s.analysisService.analyze("nonexistent").map { result =>
        assert(result.isLeft)
      }
    }
  }

  // --- HTTP Route Tests ---

  test("Routes - GET /health returns 200") {
    for
      app <- makeApp
      req = Request[IO](Method.GET, uri"/health")
      resp <- app.run(req)
      body <- resp.as[Json]
    yield
      assertEquals(resp.status, Status.Ok)
      assertEquals(body.hcursor.get[String]("status").toOption, Some("ok"))
  }

  test("Routes - POST /api/agents creates agent and GET retrieves it") {
    makeApp.flatMap { app =>
      val createBody = CreateAgentRequest("RouteAgent", "From route test", List("test")).asJson
      val createReq = Request[IO](Method.POST, uri"/api/agents").withEntity(createBody)
      for
        createResp <- app.run(createReq)
        created <- createResp.as[Json]
        agentId = created.hcursor.get[String]("id").toOption.get
        getReq = Request[IO](Method.GET, Uri.unsafeFromString(s"/api/agents/$agentId"))
        getResp <- app.run(getReq)
        retrieved <- getResp.as[Json]
      yield
        assertEquals(createResp.status, Status.Created)
        assertEquals(getResp.status, Status.Ok)
        assertEquals(retrieved.hcursor.get[String]("name").toOption, Some("RouteAgent"))
    }
  }

  test("Routes - GET /api/agents/nonexistent returns 404") {
    for
      app <- makeApp
      req = Request[IO](Method.GET, uri"/api/agents/nonexistent")
      resp <- app.run(req)
    yield assertEquals(resp.status, Status.NotFound)
  }

  test("Routes - POST /api/workflows creates and GET /api/stats returns counts") {
    makeApp.flatMap { app =>
      val agentBody = CreateAgentRequest("StatsAgent", "For stats", List("stat")).asJson
      val agentReq = Request[IO](Method.POST, uri"/api/agents").withEntity(agentBody)
      for
        agentResp <- app.run(agentReq)
        agentJson <- agentResp.as[Json]
        agentId = agentJson.hcursor.get[String]("id").toOption.get
        wfBody = CreateWorkflowRequest("StatsWF", List(CreateNodeRequest(agentId, Nil))).asJson
        wfReq = Request[IO](Method.POST, uri"/api/workflows").withEntity(wfBody)
        _ <- app.run(wfReq)
        statsReq = Request[IO](Method.GET, uri"/api/stats")
        statsResp <- app.run(statsReq)
        stats <- statsResp.as[Json]
      yield
        assertEquals(statsResp.status, Status.Ok)
        assertEquals(stats.hcursor.get[Int]("totalAgents").toOption, Some(1))
        assertEquals(stats.hcursor.get[Int]("totalWorkflows").toOption, Some(1))
    }
  }

  test("Routes - POST /api/workflows with cycle returns 400") {
    makeApp.flatMap { app =>
      val wfBody = CreateWorkflowRequest(
        "CyclicWF",
        List(
          CreateNodeRequest("a1", List("node-1")),
          CreateNodeRequest("a2", List("node-0"))
        )
      ).asJson
      val wfReq = Request[IO](Method.POST, uri"/api/workflows").withEntity(wfBody)
      app.run(wfReq).map { resp =>
        assertEquals(resp.status, Status.BadRequest)
      }
    }
  }

  test("Routes - full workflow execute and logs flow") {
    makeApp.flatMap { app =>
      val agentBody = CreateAgentRequest("FlowAgent", "For flow", List("flow")).asJson
      val agentReq = Request[IO](Method.POST, uri"/api/agents").withEntity(agentBody)
      for
        agentResp <- app.run(agentReq)
        agentJson <- agentResp.as[Json]
        agentId = agentJson.hcursor.get[String]("id").toOption.get
        wfBody = CreateWorkflowRequest(
          "FlowWF",
          List(
            CreateNodeRequest(agentId, Nil),
            CreateNodeRequest(agentId, List("node-0"))
          )
        ).asJson
        wfReq = Request[IO](Method.POST, uri"/api/workflows").withEntity(wfBody)
        wfResp <- app.run(wfReq)
        wfJson <- wfResp.as[Json]
        wfId = wfJson.hcursor.get[String]("id").toOption.get
        execReq = Request[IO](Method.POST, Uri.unsafeFromString(s"/api/workflows/$wfId/execute"))
        execResp <- app.run(execReq)
        execJson <- execResp.as[Json]
        logsReq = Request[IO](Method.GET, Uri.unsafeFromString(s"/api/workflows/$wfId/logs"))
        logsResp <- app.run(logsReq)
        logsJson <- logsResp.as[Json]
      yield
        assertEquals(execResp.status, Status.Ok)
        assertEquals(execJson.hcursor.get[String]("status").toOption, Some("Completed"))
        assertEquals(logsResp.status, Status.Ok)
        assert(logsJson.asArray.exists(_.size == 2))
    }
  }
