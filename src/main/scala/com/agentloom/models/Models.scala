package com.agentloom.models

import java.time.Instant

enum NodeStatus:
  case Pending, Running, Completed, Failed, Skipped

enum WorkflowStatus:
  case Draft, Running, Completed, Failed

final case class Agent(
    id: String,
    name: String,
    description: String,
    capabilities: List[String]
)

final case class WorkflowNode(
    id: String,
    agentId: String,
    dependsOn: List[String],
    status: NodeStatus
)

final case class Workflow(
    id: String,
    name: String,
    nodes: List[WorkflowNode],
    status: WorkflowStatus
)

final case class ExecutionLog(
    nodeId: String,
    agentId: String,
    input: String,
    output: String,
    startTime: Instant,
    endTime: Instant,
    status: NodeStatus
)

final case class StatsData(
    totalAgents: Int,
    totalWorkflows: Int,
    completedWorkflows: Int,
    failedWorkflows: Int
)

final case class CreateAgentRequest(
    name: String,
    description: String,
    capabilities: List[String]
)

final case class CreateWorkflowRequest(
    name: String,
    nodes: List[CreateNodeRequest]
)

final case class CreateNodeRequest(
    agentId: String,
    dependsOn: List[String]
)

final case class AnalysisResult(
    workflowId: String,
    bottlenecks: List[String],
    suggestions: List[String],
    summary: String
)

final case class ErrorResponse(error: String)
final case class SuccessResponse(message: String)
final case class HealthResponse(status: String, timestamp: Instant)
