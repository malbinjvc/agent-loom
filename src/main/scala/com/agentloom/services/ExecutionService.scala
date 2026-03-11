package com.agentloom.services

import cats.effect.IO
import cats.effect.Ref
import cats.syntax.all.*
import com.agentloom.models.*
import java.time.Instant

trait ExecutionService:
  def execute(workflowId: String): IO[Either[String, Workflow]]
  def getLogs(workflowId: String): IO[List[ExecutionLog]]

object ExecutionService:
  def make(
      logsRef: Ref[IO, Map[String, List[ExecutionLog]]],
      workflowService: WorkflowService,
      agentService: AgentService
  ): ExecutionService =
    new ExecutionService:
      def execute(workflowId: String): IO[Either[String, Workflow]] =
        workflowService.get(workflowId).flatMap {
          case None => IO.pure(Left("Workflow not found"))
          case Some(workflow) =>
            workflow.status match
              case WorkflowStatus.Running =>
                IO.pure(Left("Workflow is already running"))
              case _ =>
                runWorkflow(workflow)
        }

      def getLogs(workflowId: String): IO[List[ExecutionLog]] =
        logsRef.get.map(_.getOrElse(workflowId, Nil))

      private def runWorkflow(workflow: Workflow): IO[Either[String, Workflow]] =
        workflowService.topologicalSort(workflow.nodes) match
          case Left(err) => IO.pure(Left(err))
          case Right(sortedNodes) =>
            val runningWorkflow = workflow.copy(status = WorkflowStatus.Running)
            workflowService.update(runningWorkflow) *>
              executeNodes(workflow.id, sortedNodes, Map.empty).flatMap { results =>
                val updatedNodes = results.map(_._1)
                val allLogs = results.map(_._2)
                val hasFailed = updatedNodes.exists(_.status == NodeStatus.Failed)
                val finalStatus =
                  if hasFailed then WorkflowStatus.Failed
                  else WorkflowStatus.Completed
                val finalWorkflow = workflow.copy(
                  nodes = updatedNodes,
                  status = finalStatus
                )
                workflowService.update(finalWorkflow) *>
                  logsRef.update(_ + (workflow.id -> allLogs)) *>
                  IO.pure(Right(finalWorkflow))
              }

      private def executeNodes(
          workflowId: String,
          nodes: List[WorkflowNode],
          outputs: Map[String, String]
      ): IO[List[(WorkflowNode, ExecutionLog)]] =
        nodes match
          case Nil => IO.pure(Nil)
          case node :: rest =>
            val depsCompleted = node.dependsOn.forall(outputs.contains)
            if !depsCompleted then
              val skippedNode = node.copy(status = NodeStatus.Skipped)
              val now = Instant.now()
              val log = ExecutionLog(
                node.id, node.agentId, "", "Skipped: dependencies not met",
                now, now, NodeStatus.Skipped
              )
              executeNodes(workflowId, rest, outputs).map((skippedNode, log) :: _)
            else
              val input = node.dependsOn.flatMap(outputs.get).mkString("; ")
              executeNode(node, input).flatMap { case (updatedNode, log) =>
                val newOutputs =
                  if updatedNode.status == NodeStatus.Completed then outputs + (node.id -> log.output)
                  else outputs
                executeNodes(workflowId, rest, newOutputs).map((updatedNode, log) :: _)
              }

      private def executeNode(node: WorkflowNode, input: String): IO[(WorkflowNode, ExecutionLog)] =
        for
          startTime <- IO(Instant.now())
          agent <- agentService.get(node.agentId)
          agentName = agent.map(_.name).getOrElse("unknown")
          output = s"Result from $agentName processing: ${if input.isEmpty then "initial input" else input}"
          endTime <- IO(Instant.now())
          completedNode = node.copy(status = NodeStatus.Completed)
          log = ExecutionLog(
            node.id, node.agentId, input, output,
            startTime, endTime, NodeStatus.Completed
          )
        yield (completedNode, log)
