package org.rknown.backend.core.proto

import com.google.protobuf.UnsafeByteOperations
import org.apache.jena
import org.apache.jena.rdf.model
import org.apache.jena.riot.{RDFDataMgr, RDFFormat, RDFLanguages}
import org.rknown.backend.core.http.util.ImmutableModel
import org.rknown.backend.core.models.data.TripleOps.{PimpedTripleSeq, ResourceFeature}
import org.rknown.backend.core.models.data.{Note, ResourceRelation, Tag}
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.ProtoConversions.{PimpedModelForProto, ProtoFormat, ProtoReader, ProtoWriter}
import org.rknown.backend.core.protobuf.models.ml.{Kg, KgEntity, KgId, KgRelation}
import org.rknown.backend.core.protobuf.models.rdf._
import org.rknown.backend.core.rdf
import org.rknown.backend.core.rdf.Triple
import org.rknown.backend.core.rdf.Triple.{PimpedInputStream, RdfTriple, StringTriple}
import spray.json.deserializationError

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

object RdfFormats {

  implicit val prefixProtoFormat: ProtoFormat[Prefix, rdf.Prefix] = new ProtoFormat[Prefix, rdf.Prefix] {
    def read(proto: Prefix): rdf.Prefix = rdf.Prefix(proto.prefix, proto.nameSpace)

    def write(model: rdf.Prefix): Prefix = Prefix(model.prefix, model.nameSpace)
  }

  implicit val tripleItemProtoFormat: ProtoFormat[TripleItem, rdf.TripleItem] = new ProtoFormat[TripleItem, rdf.TripleItem] {
    def read(proto: TripleItem): rdf.TripleItem = proto match {
      case TripleItem.Empty => deserializationError("Empty triple item is not defined.")
      case x: TripleItemLongUri => x.fromProto
      case x: TripleItemPrefixedUri => x.fromProto
      case x: TripleItemBlankNode => x.fromProto
      case x: TripleItemText => x.fromProto
      case x: TripleItemNumber => x.fromProto
      case x: TripleItemBoolean => x.fromProto
    }

    def write(model: rdf.TripleItem): TripleItem = model match {
      case x: rdf.TripleItem.LongUri => x.toProto
      case x: rdf.TripleItem.PrefixedUri => x.toProto
      case x: rdf.TripleItem.BlankNode => x.toProto
      case x: rdf.TripleItem.Text => x.toProto
      case x: rdf.TripleItem.BooleanValue => x.toProto
      case x: rdf.TripleItem.Number => x.toProto
      case _ => throw new IllegalArgumentException
    }
  }

  implicit val tripleItemIdentifierProtoFormat: ProtoFormat[TripleItemIdentifier, rdf.TripleItem.Identifier] = new ProtoFormat[TripleItemIdentifier, rdf.TripleItem.Identifier] {
    def read(proto: TripleItemIdentifier): rdf.TripleItem.Identifier = proto.value.longUri.map(_.fromProto)
      .orElse(proto.value.prefixedUri.map(_.fromProto))
      .orElse(proto.value.blankNode.map(_.fromProto))
      .getOrElse(deserializationError("Invalid triple item identifier."))

    def write(model: rdf.TripleItem.Identifier): TripleItemIdentifier = model match {
      case x: rdf.TripleItem.LongUri => TripleItemIdentifier(TripleItemIdentifier.Value.LongUri(x.toProto))
      case x: rdf.TripleItem.PrefixedUri => TripleItemIdentifier(TripleItemIdentifier.Value.PrefixedUri(x.toProto))
      case x: rdf.TripleItem.BlankNode => TripleItemIdentifier(TripleItemIdentifier.Value.BlankNode(x.toProto))
    }
  }

  implicit val tripleItemUriProtoFormat: ProtoFormat[TripleItemUri, rdf.TripleItem.Uri] = new ProtoFormat[TripleItemUri, rdf.TripleItem.Uri] {
    def read(proto: TripleItemUri): rdf.TripleItem.Uri = proto.value.longUri.map(_.fromProto)
      .orElse(proto.value.prefixedUri.map(_.fromProto))
      .getOrElse(deserializationError("Invalid triple item uri."))

    def write(model: rdf.TripleItem.Uri): TripleItemUri = model match {
      case x: rdf.TripleItem.LongUri => TripleItemUri(TripleItemUri.Value.LongUri(x.toProto))
      case x: rdf.TripleItem.PrefixedUri => TripleItemUri(TripleItemUri.Value.PrefixedUri(x.toProto))
    }
  }

  implicit val tripleItemLongUriProtoFormat: ProtoFormat[TripleItemLongUri, rdf.TripleItem.LongUri] = new ProtoFormat[TripleItemLongUri, rdf.TripleItem.LongUri] {
    def read(proto: TripleItemLongUri): rdf.TripleItem.LongUri = rdf.TripleItem.LongUri(proto.uri)

    def write(model: rdf.TripleItem.LongUri): TripleItemLongUri = TripleItemLongUri(model.label)
  }

  implicit val tripleItemPrefixedUriProtoFormat: ProtoFormat[TripleItemPrefixedUri, rdf.TripleItem.PrefixedUri] = new ProtoFormat[TripleItemPrefixedUri, rdf.TripleItem.PrefixedUri] {
    def read(proto: TripleItemPrefixedUri): rdf.TripleItem.PrefixedUri = rdf.TripleItem.PrefixedUri(proto.prefix.fromProto[rdf.Prefix], proto.localName)

    def write(model: rdf.TripleItem.PrefixedUri): TripleItemPrefixedUri = TripleItemPrefixedUri(Option(model.prefix).toProto, model.localName)
  }

  implicit val tripleItemBlankNodeProtoFormat: ProtoFormat[TripleItemBlankNode, rdf.TripleItem.BlankNode] = new ProtoFormat[TripleItemBlankNode, rdf.TripleItem.BlankNode] {
    def read(proto: TripleItemBlankNode): rdf.TripleItem.BlankNode = rdf.TripleItem.BlankNode(proto.id)

    def write(model: rdf.TripleItem.BlankNode): TripleItemBlankNode = TripleItemBlankNode(model.id)
  }

  implicit val tripleItemTextProtoFormat: ProtoFormat[TripleItemText, rdf.TripleItem.Text] = new ProtoFormat[TripleItemText, rdf.TripleItem.Text] {
    def read(proto: TripleItemText): rdf.TripleItem.Text = rdf.TripleItem.Text(proto.value, if (proto.lang.isEmpty) None else Some(proto.lang))

    def write(model: rdf.TripleItem.Text): TripleItemText = TripleItemText(model.value, model.lang.getOrElse(""))
  }

  implicit val tripleItemBooleanValueProtoFormat: ProtoFormat[TripleItemBoolean, rdf.TripleItem.BooleanValue] = new ProtoFormat[TripleItemBoolean, rdf.TripleItem.BooleanValue] {
    def read(proto: TripleItemBoolean): rdf.TripleItem.BooleanValue = rdf.TripleItem.BooleanValue(proto.value)

    def write(model: rdf.TripleItem.BooleanValue): TripleItemBoolean = TripleItemBoolean(model.value)
  }

  implicit val tripleItemNumberProtoFormat: ProtoFormat[TripleItemNumber, rdf.TripleItem.Number] = new ProtoFormat[TripleItemNumber, rdf.TripleItem.Number] {
    def read(proto: TripleItemNumber): rdf.TripleItem.Number = proto.value.integerValue.map(rdf.TripleItem.Number(_))
      .orElse(proto.value.doubleValue.map(rdf.TripleItem.Number(_)))
      .orElse(proto.value.longValue.map(rdf.TripleItem.Number(_)))
      .orElse(proto.value.floatValue.map(rdf.TripleItem.Number(_)))
      .orElse(proto.value.bytesValue.collect {
        case x if x.size() == 1 => rdf.TripleItem.Number(x.byteAt(0))
        case x if x.size() == 2 => rdf.TripleItem.Number(x.asReadOnlyByteBuffer().getShort)
      }).getOrElse(deserializationError("Invalid number."))

    def write(model: rdf.TripleItem.Number): TripleItemNumber = model match {
      case rdf.TripleItem.Number.IntNumber(x) => TripleItemNumber(TripleItemNumber.Value.IntegerValue(x))
      case rdf.TripleItem.Number.DoubleNumber(x) => TripleItemNumber(TripleItemNumber.Value.DoubleValue(x))
      case rdf.TripleItem.Number.LongNumber(x) => TripleItemNumber(TripleItemNumber.Value.LongValue(x))
      case rdf.TripleItem.Number.ByteNumber(x) => TripleItemNumber(TripleItemNumber.Value.BytesValue(UnsafeByteOperations.unsafeWrap(Array(x))))
      case rdf.TripleItem.Number.FloatNumber(x) => TripleItemNumber(TripleItemNumber.Value.FloatValue(x))
      case rdf.TripleItem.Number.ShortNumber(x) => TripleItemNumber(TripleItemNumber.Value.BytesValue(UnsafeByteOperations.unsafeWrap(ByteBuffer.allocate(2).putShort(x).array())))
      case _ => throw new IllegalArgumentException
    }
  }

  implicit val rdfImmutableModelProtoFormat: ProtoFormat[Model, ImmutableModel] = new ProtoFormat[Model, ImmutableModel] {
    def read(proto: Model): ImmutableModel = ImmutableModel(proto.lang, proto.data.toByteArray)

    def write(_model: ImmutableModel): Model = Model(_model.lang, UnsafeByteOperations.unsafeWrap(_model.data))
  }

  implicit val rdfModelProtoReader: ProtoReader[Model, jena.rdf.model.Model] = (proto: Model) => proto.data.newInput().model(RDFLanguages.nameToLang(proto.lang))

  implicit def rdfModelProtoWriter(implicit rdfFormat: RDFFormat): ProtoWriter[model.Model, Model] = (_model: model.Model) => {
    val bos = new ByteArrayOutputStream()
    RDFDataMgr.write(bos, _model, rdfFormat)
    Model(rdfFormat.getLang.getName, UnsafeByteOperations.unsafeWrap(bos.toByteArray))
  }

  implicit val stringTripleProtoFormat: ProtoFormat[TripleString, StringTriple] = new ProtoFormat[TripleString, StringTriple] {
    def read(proto: TripleString): StringTriple = Triple(proto.s, proto.p, proto.o)

    def write(model: StringTriple): TripleString = TripleString(model.subject, model.predicate, model.`object`)
  }

  implicit val triplesToKgProtoReader: ProtoWriter[Iterable[RdfTriple], Kg] = (model: Iterable[RdfTriple]) => {
    val rf = model.toResourceFeatures(false)
    val entities = collection.immutable.Seq.newBuilder[KgEntity]
    val relations = collection.immutable.Seq.newBuilder[KgRelation]
    rf.foreach { case (uri, features) =>
      val names = collection.immutable.Seq.newBuilder[String]
      val notes = collection.immutable.Seq.newBuilder[String]
      val stags = collection.immutable.Seq.newBuilder[String]
      val tags = collection.immutable.Seq.newBuilder[String]
      features.foreach {
        case ResourceFeature.Description(description) => description match {
          case Note.Text(_, note, _, _, _) => notes.addOne(note)
          case user: Tag.User => tags.addOne(user.name)
          case Tag.Semantic(name) => stags.addOne(name)
          case _ =>
        }
        case ResourceFeature.Relation(resourceRelation) => resourceRelation match {
          case ResourceRelation.Direct((_, relation), target) =>
            relations.addOne(KgRelation(uri.label, target.label, relation))
          case ResourceRelation.DirectNonRelation(target) =>
            relations.addOne(KgRelation(uri.label, target.label))
          case ResourceRelation.TransparentRelation(target) =>
            relations.addOne(KgRelation(uri.label, target.label))
          case _ =>
        }
        case ResourceFeature.Label(label) => names.addOne(label.value)
      }
      entities.addOne(
        KgEntity(
          Some(KgId(KgId.Value.Uri(uri.label))),
          names.result(),
          stags.result(),
          tags.result(),
          notes.result()
        )
      )
    }
    Kg(entities.result(), relations.result())
  }

}