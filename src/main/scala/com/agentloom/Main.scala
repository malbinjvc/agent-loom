package com.agentloom

import cats.effect.*
import com.agentloom.clients.MockClaudeClient
import com.agentloom.models.*
import com.agentloom.routes.Routes
import com.agentloom.services.*
import com.comcast.ip4s.*
import org.http4s.ember.server.EmberServerBuilder
import org.http4s.server.Router

object Main extends IOApp:

  def run(args: List[String]): IO[ExitCode] =
    for
      agentsRef <- Ref.of[IO, Map[String, Agent]](Map.empty)
      workflowsRef <- Ref.of[IO, Map[String, Workflow]](Map.empty)
      logsRef <- Ref.of[IO, Map[String, List[ExecutionLog]]](Map.empty)

      agentService = AgentService.make(agentsRef)
      workflowService = WorkflowService.make(workflowsRef)
      executionService = ExecutionService.make(logsRef, workflowService, agentService)
      claudeClient = MockClaudeClient.make
      analysisService = AnalysisService.make(workflowService, agentService, claudeClient)

      httpApp = Router(
        "/" -> Routes.allRoutes(agentService, workflowService, executionService, analysisService)
      ).orNotFound

      _ <- IO.println("AgentLoom server starting on port 8080...")
      _ <- EmberServerBuilder
        .default[IO]
        .withHost(host"0.0.0.0")
        .withPort(port"8080")
        .withHttpApp(httpApp)
        .build
        .useForever
    yield ExitCode.Success
