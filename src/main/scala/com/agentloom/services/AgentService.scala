package com.agentloom.services

import cats.effect.IO
import cats.effect.Ref
import com.agentloom.models.*
import java.util.UUID

trait AgentService:
  def create(request: CreateAgentRequest): IO[Agent]
  def get(id: String): IO[Option[Agent]]
  def list: IO[List[Agent]]
  def delete(id: String): IO[Boolean]
  def count: IO[Int]

object AgentService:
  def make(ref: Ref[IO, Map[String, Agent]]): AgentService =
    new AgentService:
      def create(request: CreateAgentRequest): IO[Agent] =
        for
          id <- IO(UUID.randomUUID().toString)
          agent = Agent(id, request.name, request.description, request.capabilities)
          _ <- ref.update(_ + (id -> agent))
        yield agent

      def get(id: String): IO[Option[Agent]] =
        ref.get.map(_.get(id))

      def list: IO[List[Agent]] =
        ref.get.map(_.values.toList)

      def delete(id: String): IO[Boolean] =
        ref.modify { agents =>
          if agents.contains(id) then (agents - id, true)
          else (agents, false)
        }

      def count: IO[Int] =
        ref.get.map(_.size)
