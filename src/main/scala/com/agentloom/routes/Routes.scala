package com.agentloom.routes

import cats.effect.IO
import cats.syntax.all.*
import com.agentloom.codecs.Codecs.given
import com.agentloom.models.*
import com.agentloom.services.*
import io.circe.syntax.*
import org.http4s.*
import org.http4s.circe.*
import org.http4s.circe.CirceEntityEncoder.circeEntityEncoder
import org.http4s.dsl.io.*

object Routes:

  given EntityDecoder[IO, CreateAgentRequest] = jsonOf[IO, CreateAgentRequest]
  given EntityDecoder[IO, CreateWorkflowRequest] = jsonOf[IO, CreateWorkflowRequest]

  def healthRoutes: HttpRoutes[IO] =
    HttpRoutes.of[IO] {
      case GET -> Root / "health" =>
        Ok(HealthResponse("ok", java.time.Instant.now()).asJson)
    }

  def agentRoutes(agentService: AgentService): HttpRoutes[IO] =
    HttpRoutes.of[IO] {
      case req @ POST -> Root / "api" / "agents" =>
        req.as[CreateAgentRequest].flatMap { createReq =>
          agentService.create(createReq).flatMap(agent => Created(agent.asJson))
        }

      case GET -> Root / "api" / "agents" =>
        agentService.list.flatMap(agents => Ok(agents.asJson))

      case GET -> Root / "api" / "agents" / id =>
        agentService.get(id).flatMap {
          case Some(agent) => Ok(agent.asJson)
          case None        => NotFound(ErrorResponse("Agent not found").asJson)
        }

      case DELETE -> Root / "api" / "agents" / id =>
        agentService.delete(id).flatMap {
          case true  => Ok(SuccessResponse("Agent deleted").asJson)
          case false => NotFound(ErrorResponse("Agent not found").asJson)
        }
    }

  def workflowRoutes(
      workflowService: WorkflowService,
      executionService: ExecutionService,
      analysisService: AnalysisService
  ): HttpRoutes[IO] =
    HttpRoutes.of[IO] {
      case req @ POST -> Root / "api" / "workflows" =>
        req.as[CreateWorkflowRequest].flatMap { createReq =>
          workflowService.create(createReq).flatMap {
            case Right(wf)  => Created(wf.asJson)
            case Left(err)  => BadRequest(ErrorResponse(err).asJson)
          }
        }

      case GET -> Root / "api" / "workflows" =>
        workflowService.list.flatMap(wfs => Ok(wfs.asJson))

      case GET -> Root / "api" / "workflows" / id =>
        workflowService.get(id).flatMap {
          case Some(wf) => Ok(wf.asJson)
          case None     => NotFound(ErrorResponse("Workflow not found").asJson)
        }

      case DELETE -> Root / "api" / "workflows" / id =>
        workflowService.delete(id).flatMap {
          case true  => Ok(SuccessResponse("Workflow deleted").asJson)
          case false => NotFound(ErrorResponse("Workflow not found").asJson)
        }

      case POST -> Root / "api" / "workflows" / id / "execute" =>
        executionService.execute(id).flatMap {
          case Right(wf)  => Ok(wf.asJson)
          case Left(err)  => BadRequest(ErrorResponse(err).asJson)
        }

      case GET -> Root / "api" / "workflows" / id / "logs" =>
        executionService.getLogs(id).flatMap(logs => Ok(logs.asJson))

      case POST -> Root / "api" / "workflows" / id / "analyze" =>
        analysisService.analyze(id).flatMap {
          case Right(result) => Ok(result.asJson)
          case Left(err)     => NotFound(ErrorResponse(err).asJson)
        }
    }

  def statsRoutes(
      agentService: AgentService,
      workflowService: WorkflowService
  ): HttpRoutes[IO] =
    HttpRoutes.of[IO] {
      case GET -> Root / "api" / "stats" =>
        for
          totalAgents <- agentService.count
          totalWorkflows <- workflowService.count
          completed <- workflowService.countByStatus(WorkflowStatus.Completed)
          failed <- workflowService.countByStatus(WorkflowStatus.Failed)
          resp <- Ok(StatsData(totalAgents, totalWorkflows, completed, failed).asJson)
        yield resp
    }

  def allRoutes(
      agentService: AgentService,
      workflowService: WorkflowService,
      executionService: ExecutionService,
      analysisService: AnalysisService
  ): HttpRoutes[IO] =
    healthRoutes <+> agentRoutes(agentService) <+>
      workflowRoutes(workflowService, executionService, analysisService) <+>
      statsRoutes(agentService, workflowService)
