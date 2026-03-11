package com.agentloom.services

import cats.effect.IO
import com.agentloom.clients.ClaudeClient
import com.agentloom.models.*

trait AnalysisService:
  def analyze(workflowId: String): IO[Either[String, AnalysisResult]]

object AnalysisService:
  def make(
      workflowService: WorkflowService,
      agentService: AgentService,
      claudeClient: ClaudeClient
  ): AnalysisService =
    new AnalysisService:
      def analyze(workflowId: String): IO[Either[String, AnalysisResult]] =
        workflowService.get(workflowId).flatMap {
          case None => IO.pure(Left("Workflow not found"))
          case Some(workflow) =>
            claudeClient.analyzeWorkflow(workflow).map { result =>
              Right(result)
            }
        }
