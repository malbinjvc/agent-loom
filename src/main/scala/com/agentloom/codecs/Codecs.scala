package com.agentloom.codecs

import com.agentloom.models.*
import io.circe.*
import io.circe.generic.semiauto.*
import java.time.Instant

object Codecs:

  // Instant codec
  given Encoder[Instant] = Encoder.encodeString.contramap(_.toString)
  given Decoder[Instant] = Decoder.decodeString.emap { s =>
    try Right(Instant.parse(s))
    catch case _: Exception => Left(s"Invalid instant: $s")
  }

  // NodeStatus codec
  given Encoder[NodeStatus] = Encoder.encodeString.contramap(_.toString)
  given Decoder[NodeStatus] = Decoder.decodeString.emap { s =>
    try Right(NodeStatus.valueOf(s))
    catch case _: Exception => Left(s"Invalid NodeStatus: $s")
  }

  // WorkflowStatus codec
  given Encoder[WorkflowStatus] = Encoder.encodeString.contramap(_.toString)
  given Decoder[WorkflowStatus] = Decoder.decodeString.emap { s =>
    try Right(WorkflowStatus.valueOf(s))
    catch case _: Exception => Left(s"Invalid WorkflowStatus: $s")
  }

  // Model codecs
  given Encoder[Agent] = deriveEncoder[Agent]
  given Decoder[Agent] = deriveDecoder[Agent]

  given Encoder[WorkflowNode] = deriveEncoder[WorkflowNode]
  given Decoder[WorkflowNode] = deriveDecoder[WorkflowNode]

  given Encoder[Workflow] = deriveEncoder[Workflow]
  given Decoder[Workflow] = deriveDecoder[Workflow]

  given Encoder[ExecutionLog] = deriveEncoder[ExecutionLog]
  given Decoder[ExecutionLog] = deriveDecoder[ExecutionLog]

  given Encoder[StatsData] = deriveEncoder[StatsData]
  given Decoder[StatsData] = deriveDecoder[StatsData]

  given Encoder[CreateAgentRequest] = deriveEncoder[CreateAgentRequest]
  given Decoder[CreateAgentRequest] = deriveDecoder[CreateAgentRequest]

  given Encoder[CreateWorkflowRequest] = deriveEncoder[CreateWorkflowRequest]
  given Decoder[CreateWorkflowRequest] = deriveDecoder[CreateWorkflowRequest]

  given Encoder[CreateNodeRequest] = deriveEncoder[CreateNodeRequest]
  given Decoder[CreateNodeRequest] = deriveDecoder[CreateNodeRequest]

  given Encoder[AnalysisResult] = deriveEncoder[AnalysisResult]
  given Decoder[AnalysisResult] = deriveDecoder[AnalysisResult]

  given Encoder[ErrorResponse] = deriveEncoder[ErrorResponse]
  given Decoder[ErrorResponse] = deriveDecoder[ErrorResponse]

  given Encoder[SuccessResponse] = deriveEncoder[SuccessResponse]
  given Decoder[SuccessResponse] = deriveDecoder[SuccessResponse]

  given Encoder[HealthResponse] = deriveEncoder[HealthResponse]
  given Decoder[HealthResponse] = deriveDecoder[HealthResponse]
