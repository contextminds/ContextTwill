package org.rknown.backend.core.proto

import com.google.protobuf.empty
import com.google.protobuf.duration.{Duration => ProtoDuration}
import com.google.protobuf.timestamp.Timestamp
import io.grpc.Status
import org.rknown.backend.core.proto.GrpcStatus.PimpedStatus
import org.rknown.backend.core.proto.ProtoConversions.{Conform, Empty, ProtoFormat, ProtoReader, ProtoWriter}
import org.rknown.backend.core.util.FutureOps.NoData
import scalapb.GeneratedSealedOneof

import java.time.Instant
import scala.collection.compat.Factory
import scala.concurrent.duration.FiniteDuration
import scala.concurrent.{ExecutionContext, Future}
import scala.jdk.DurationConverters.{JavaDurationOps, ScalaDurationOps}

object CommonFormats {

  implicit object StringProtoFormat extends Conform[String]

  implicit object BooleanProtoFormat extends Conform[Boolean]

  private def colProtoReader[P, M, C[X] <: Iterable[X]](factory: Factory[M, C[M]])(implicit reader: ProtoReader[P, M]): ProtoReader[Seq[P], C[M]] = (proto: Seq[P]) => proto.iterator.map(reader.read).to(factory)

  private def colProtoWriter[P, M, C[X] <: Iterable[X]](implicit writer: ProtoWriter[M, P]): ProtoWriter[C[M], Seq[P]] = (model: C[M]) => model.iterator.map(writer.write).toSeq

  implicit def mapProtoReader[P, M1, M2](implicit format: ProtoReader[P, (M1, M2)]): ProtoReader[Seq[P], Map[M1, M2]] = (proto: Seq[P]) => proto.iterator.map(format.read).toMap

  implicit def mapProtoWriter[P, M1, M2](implicit format: ProtoWriter[(M1, M2), P]): ProtoWriter[Map[M1, M2], Seq[P]] = (model: Map[M1, M2]) => model.iterator.map(format.write).toSeq

  implicit def indexedSeqProtoReader[P, M](implicit format: ProtoReader[P, M]): ProtoReader[Seq[P], IndexedSeq[M]] = colProtoReader(IndexedSeq)

  implicit def indexedSeqProtoWriter[P, M](implicit format: ProtoWriter[M, P]): ProtoWriter[IndexedSeq[M], Seq[P]] = colProtoWriter

  implicit def setProtoReader[P, M](implicit format: ProtoReader[P, M]): ProtoReader[Seq[P], Set[M]] = colProtoReader(Set)

  implicit def setProtoWriter[P, M](implicit format: ProtoWriter[M, P]): ProtoWriter[Set[M], Seq[P]] = colProtoWriter

  implicit def seqProtoReader[P, M](implicit format: ProtoReader[P, M]): ProtoReader[Seq[P], Seq[M]] = colProtoReader(Seq)

  implicit def seqProtoWriter[P, M](implicit format: ProtoWriter[M, P]): ProtoWriter[Seq[M], Seq[P]] = colProtoWriter

  implicit def iterableProtoReader[P, M](implicit format: ProtoReader[P, M]): ProtoReader[Seq[P], Iterable[M]] = colProtoReader(Iterable)

  implicit def iterableProtoWriter[P, M](implicit format: ProtoWriter[M, P]): ProtoWriter[Iterable[M], Seq[P]] = colProtoWriter

  implicit def optProtoReader[P, M](implicit format: ProtoReader[P, M]): ProtoReader[Option[P], Option[M]] = (proto: Option[P]) => proto.map(format.read)

  implicit def optProtoWriter[P, M](implicit format: ProtoWriter[M, P]): ProtoWriter[Option[M], Option[P]] = (model: Option[M]) => model.map(format.write)

  implicit def optSealedReader[P <: GeneratedSealedOneof, M](implicit format: ProtoReader[P, M], empty: Empty[P]): ProtoReader[P, Option[M]] = (proto: P) => if (proto.isDefined) Some(format.read(proto)) else None

  implicit def optSealedWriter[P <: GeneratedSealedOneof, M](implicit format: ProtoWriter[M, P], empty: Empty[P]): ProtoWriter[Option[M], P] = (model: Option[M]) => model.map(format.write).getOrElse(empty.empty)

  implicit def optGetProtoReader[P, M](implicit reader: ProtoReader[P, M]): ProtoReader[Option[P], M] = (proto: Option[P]) => proto.map(reader.read).get

  //implicit def optGetProtoWriter[P, M](implicit writer: ProtoWriter[M, P]): ProtoWriter[M, Option[P]] = (model: M) => Some(writer.write(model))

  implicit def futureProtoWriter[P, M](implicit writer: ProtoWriter[M, P], ec: ExecutionContext): ProtoWriter[Future[M], Future[P]] = (model: Future[M]) => Status.INTERNAL.handle(model).map(writer.write)

  implicit def futureProtoReader[P, M](implicit reader: ProtoReader[P, M], ec: ExecutionContext): ProtoReader[Future[P], Future[M]] = (proto: Future[P]) => proto.map(reader.read)

  implicit val instantProtoFormat: ProtoFormat[Timestamp, Instant] = new ProtoFormat[Timestamp, Instant] {
    def read(proto: Timestamp): Instant = Instant.ofEpochSecond(proto.seconds, proto.nanos.toLong)

    def write(model: Instant): Timestamp = Timestamp(model.getEpochSecond, model.getNano)
  }

  implicit val finiteDurationProtoFormat: ProtoFormat[ProtoDuration, FiniteDuration] = new ProtoFormat[ProtoDuration, FiniteDuration] {
    def read(proto: ProtoDuration): FiniteDuration = java.time.Duration.ofSeconds(proto.seconds, proto.nanos.toLong).toScala

    def write(model: FiniteDuration): ProtoDuration = {
      val duration = model.toJava
      ProtoDuration(duration.getSeconds, duration.getNano)
    }
  }

  implicit val noDataProtoFormat: ProtoFormat[empty.Empty, NoData] = new ProtoFormat[empty.Empty, NoData] {
    def read(proto: empty.Empty): NoData = NoData

    def write(model: NoData): empty.Empty = empty.Empty()
  }

}
