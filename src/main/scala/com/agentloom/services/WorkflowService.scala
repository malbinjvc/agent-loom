package com.agentloom.services

import cats.effect.IO
import cats.effect.Ref
import cats.syntax.all.*
import com.agentloom.models.*
import java.util.UUID

trait WorkflowService:
  def create(request: CreateWorkflowRequest): IO[Either[String, Workflow]]
  def get(id: String): IO[Option[Workflow]]
  def list: IO[List[Workflow]]
  def delete(id: String): IO[Boolean]
  def update(workflow: Workflow): IO[Unit]
  def topologicalSort(nodes: List[WorkflowNode]): Either[String, List[WorkflowNode]]
  def count: IO[Int]
  def countByStatus(status: WorkflowStatus): IO[Int]

object WorkflowService:
  def make(ref: Ref[IO, Map[String, Workflow]]): WorkflowService =
    new WorkflowService:
      def create(request: CreateWorkflowRequest): IO[Either[String, Workflow]] =
        for
          wfId <- IO(UUID.randomUUID().toString)
          nodes = request.nodes.zipWithIndex.map { case (nr, idx) =>
            WorkflowNode(
              id = s"node-$idx",
              agentId = nr.agentId,
              dependsOn = nr.dependsOn,
              status = NodeStatus.Pending
            )
          }
          validationResult = validateDag(nodes)
          result <- validationResult match
            case Left(err) => IO.pure(Left(err))
            case Right(_) =>
              val workflow = Workflow(wfId, request.name, nodes, WorkflowStatus.Draft)
              ref.update(_ + (wfId -> workflow)).as(Right(workflow))
        yield result

      def get(id: String): IO[Option[Workflow]] =
        ref.get.map(_.get(id))

      def list: IO[List[Workflow]] =
        ref.get.map(_.values.toList)

      def delete(id: String): IO[Boolean] =
        ref.modify { wfs =>
          if wfs.contains(id) then (wfs - id, true)
          else (wfs, false)
        }

      def update(workflow: Workflow): IO[Unit] =
        ref.update(_ + (workflow.id -> workflow))

      def topologicalSort(nodes: List[WorkflowNode]): Either[String, List[WorkflowNode]] =
        val nodeMap = nodes.map(n => n.id -> n).toMap
        val allIds = nodes.map(_.id).toSet

        // Check for references to non-existent nodes
        val badRefs = nodes.flatMap(n => n.dependsOn.filterNot(allIds.contains))
        if badRefs.nonEmpty then
          return Left(s"References to non-existent nodes: ${badRefs.mkString(", ")}")

        // Kahn's algorithm
        val inDegree = scala.collection.mutable.Map[String, Int]()
        nodes.foreach(n => inDegree(n.id) = n.dependsOn.size)

        val adjacency = scala.collection.mutable.Map[String, List[String]]().withDefaultValue(Nil)
        nodes.foreach { n =>
          n.dependsOn.foreach { dep =>
            adjacency(dep) = n.id :: adjacency(dep)
          }
        }

        val queue = scala.collection.mutable.Queue[String]()
        inDegree.filter(_._2 == 0).keys.foreach(queue.enqueue(_))

        val sorted = scala.collection.mutable.ListBuffer[WorkflowNode]()

        while queue.nonEmpty do
          val current = queue.dequeue()
          sorted += nodeMap(current)
          adjacency(current).foreach { neighbor =>
            inDegree(neighbor) -= 1
            if inDegree(neighbor) == 0 then queue.enqueue(neighbor)
          }

        if sorted.size != nodes.size then Left("Cycle detected in workflow DAG")
        else Right(sorted.toList)

      def count: IO[Int] =
        ref.get.map(_.size)

      def countByStatus(status: WorkflowStatus): IO[Int] =
        ref.get.map(_.values.count(_.status == status))

      private def validateDag(nodes: List[WorkflowNode]): Either[String, Unit] =
        topologicalSort(nodes).map(_ => ())
