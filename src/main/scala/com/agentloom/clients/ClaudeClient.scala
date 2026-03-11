package com.agentloom.clients

import cats.effect.IO
import com.agentloom.models.*

trait ClaudeClient:
  def analyzeWorkflow(workflow: Workflow): IO[AnalysisResult]

object MockClaudeClient:
  def make: ClaudeClient =
    new ClaudeClient:
      def analyzeWorkflow(workflow: Workflow): IO[AnalysisResult] =
        IO.pure {
          val nodeCount = workflow.nodes.size
          val maxDeps = if workflow.nodes.isEmpty then 0
                        else workflow.nodes.map(_.dependsOn.size).max
          val rootNodes = workflow.nodes.filter(_.dependsOn.isEmpty)
          val leafNodes = workflow.nodes.filter { n =>
            val nodeId = n.id
            !workflow.nodes.exists(_.dependsOn.contains(nodeId))
          }

          val bottlenecks =
            if maxDeps > 2 then
              workflow.nodes.filter(_.dependsOn.size > 2).map(n =>
                s"Node ${n.id} has ${n.dependsOn.size} dependencies - potential bottleneck"
              )
            else if nodeCount > 5 then
              List("Linear chain detected - consider parallelizing independent tasks")
            else Nil

          val suggestions = List(
            s"Workflow has $nodeCount nodes with ${rootNodes.size} entry points and ${leafNodes.size} exit points",
            if maxDeps > 1 then "Consider breaking high-dependency nodes into smaller units"
            else "Dependency structure looks clean",
            if nodeCount > 3 then "Consider adding error recovery nodes for critical paths"
            else "Workflow is compact and manageable"
          )

          val summary =
            s"Analysis of '${workflow.name}': $nodeCount nodes, " +
            s"max dependency depth $maxDeps. " +
            s"Status: ${workflow.status}. " +
            s"${if bottlenecks.isEmpty then "No bottlenecks detected." else s"${bottlenecks.size} potential bottleneck(s) found."}"

          AnalysisResult(
            workflowId = workflow.id,
            bottlenecks = bottlenecks,
            suggestions = suggestions,
            summary = summary
          )
        }
