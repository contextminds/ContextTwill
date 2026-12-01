package org.rknown.backend.core.models.data

import org.rknown.backend.core.Constraints
import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models.Id
import org.rknown.backend.core.models.data.Note.Text.SubjectWithUri
import org.rknown.backend.core.rdf.Triple.RdfTriple
import org.rknown.backend.core.rdf.{Ontology, Prefix, TripleItem}

import java.time.Instant
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 12. 12. 2018.
  */
object TripleOps {

  implicit class PimpedTripleItemPrefixedUri(val tripleItem: TripleItem.PrefixedUri) extends AnyVal {
    def isDescription: Boolean = tripleItem == Ontology.`dc:description` || tripleItem.prefix == Prefix.cmd || tripleItem == Ontology.`cm:thumbnail`

    def isObjectGraph: Boolean = tripleItem.prefix == Prefix.cmg

    def graphId: Option[Long] = if (isObjectGraph) Id.Name(tripleItem.localName).toNumber.map(_.number) else None

    //    def isObjectRelation: Boolean = tripleItem.prefix == Prefix.cme

    def isDirectRelation: Boolean = List(Prefix.cmp, Prefix.icmp, Prefix.dbo, Prefix.idbo).contains(tripleItem.prefix) || tripleItem == Ontology.`cm:relatedTo` || tripleItem == Prefix.icm :+ "relatedTo"

    //def isResourceProperty: Boolean = tripleItem.isDataProperty || tripleItem.isTag

    def isDataProperty: Boolean = tripleItem.prefix == Prefix.cmd

    def isTag: Boolean = tripleItem.prefix == Prefix.cmt

    def isSemanticTag: Boolean = tripleItem.prefix == Prefix.cma

    def isNoteType: Boolean = tripleItem.label.startsWith(Ontology.`cm:RKnownNote`.label)

    def resolveSemanticTag(userTags: collection.Set[TripleItem.Uri]): Tag.Semantic = tripleItem.prefix match {
      case Prefix.cmdk => if (userTags(Ontology.`cmt:_relatedQuestion`)) Tag.Semantic.Question else Tag.Semantic.Keyword
      case Prefix.cmdh => Tag.Semantic.Heading
      case Prefix.cmda => Tag.Semantic.Article
      case Prefix.cmdt => Tag.Semantic.Topic
      case Prefix.cmdg | Prefix.cmg => Tag.Semantic.Map
      case _ =>
        if (userTags(Ontology.`cmt:_relatedQuestion`)) {
          Tag.Semantic.Question
        } else if (userTags(Ontology.`cmt:_relatedArticle`)) {
          Tag.Semantic.Article
        } else if (userTags(Ontology.`cmt:_relatedKeyword`)) {
          Tag.Semantic.Keyword
        } else if (userTags(Ontology.`cmt:_relatedHeading`)) {
          Tag.Semantic.Heading
        } else if (userTags(Ontology.`cmt:_relatedMap`)) {
          Tag.Semantic.Map
        } else {
          Tag.Semantic.Topic
        }
    }

//    def isInversed: Boolean = tripleItem.prefix match {
//      case Prefix.icmp => true
//      case Prefix.idbo => true
//      case Prefix.icm => true
//      case _ => false
//    }
//
//    def deinverse: TripleItem.PrefixedUri = tripleItem match {
//      case TripleItem.PrefixedUri(Prefix.icmp, x) => Prefix.cmp :+ x
//      case TripleItem.PrefixedUri(Prefix.icm, "relatedTo") => Ontology.`cm:relatedTo`
//      case TripleItem.PrefixedUri(Prefix.idbo, x) => Prefix.dbo :+ x
//      case x => x
//    }
//
//    def inverse: TripleItem.PrefixedUri = tripleItem match {
//      case TripleItem.PrefixedUri(Prefix("cm", _), "relatedTo") => Prefix.icm :+ "relatedTo"
//      case TripleItem.PrefixedUri(Prefix.cmp, x) => Prefix.icmp :+ x
//      case TripleItem.PrefixedUri(Prefix.dbo, x) => Prefix.idbo :+ x
//      case x => x
//    }

  }

  //  implicit class PimpedTripleItemUri(val tripleItem: TripleItem.Uri) extends AnyVal {
  //    def isLabel: Boolean = tripleItem.hasSameUriAs(Ontology.`rdfs:label`)
  //  }

  implicit class PimpedTripleItem(val tripleItem: TripleItem) extends AnyVal {
    def toOptPrefixed: Option[TripleItem.PrefixedUri] = tripleItem match {
      case x: TripleItem.PrefixedUri => Some(x)
      case _ => None
    }
  }

  /*implicit class PimpedTripleItemUri[T >: TripleItem.PrefixedUri](tripleItem: T) {
    def toPrefixed: T = tripleItem match {
      case x: TripleItem.LongUri => x.toPrefixedUri(Prefix.mainPrefixes)
      case x => x
    }

    def isLabel: Boolean = tripleItem match {
      case x: TripleItem.Uri => x.hasSameUriAs(Ontology.`rdfs:label`)
      case _ => false
    }

    def isObjectResource: Boolean = tripleItem.toPrefixed match {
      case TripleItem.PrefixedUri(Prefix.dbr, _) => true
      case TripleItem.PrefixedUri(Prefix.cmo, _) => true
      case _ => false
    }

    def isObjectRelation: Boolean = tripleItem.toPrefixed match {
      case TripleItem.PrefixedUri(Prefix.cme, _) => true
      case _ => false
    }

    def isObjectTag: Boolean = tripleItem.toPrefixed match {
      case TripleItem.PrefixedUri(Prefix.cmt, _) => true
      case _ => false
    }

    def isInversed: Boolean = tripleItem match {
      case TripleItem.PrefixedUri(Prefix.icmp, _) => true
      case TripleItem.PrefixedUri(Prefix.idbo, _) => true
      case TripleItem.PrefixedUri(Prefix.icm, _) => true
      case _ => false
    }

    def deinverse: T = tripleItem match {
      case TripleItem.PrefixedUri(Prefix.icmp, x) => Prefix.cmp :+ x
      case TripleItem.PrefixedUri(Prefix.icm, "relatedTo") => Prefix.cm :+ "relatedTo"
      case TripleItem.PrefixedUri(Prefix.idbo, x) => Prefix.dbo :+ x
      case x => x
    }

    def isDbpediaOntology: Boolean = tripleItem.toPrefixed

    def isDbpedia: Boolean = tripleItem.toPrefixed match {
      case TripleItem.PrefixedUri(Prefix.dbr, _) => true
      case _ => false
    }

    def isDescription: Boolean = tripleItem match {
      case x: TripleItem.Uri => x.hasSameUriAs(Ontology.`dc:description`) || x.toLongUri.uri.startsWith(Prefix.cmd.nameSpace)
      case _ => false
    }
  }

  implicit class PimpedTripleItem(tripleItem: TripleItem) {
    def toPrefixedIfUri: TripleItem = tripleItem match {
      case x: TripleItem.Uri => x.toPrefixed
      case x => x
    }
  }*/

  implicit class PimpedTriple(val triple: RdfTriple) extends AnyVal {
    def isValid: Boolean = {
      val isValidPredicate = triple.predicate match {
        //type
        case Ontology.`cm:type` => true
        //stitek
        case Ontology.`rdf:type` if triple.`object`.toOptPrefixed.exists(x => x.isTag || x.isSemanticTag || x.isNoteType) => true
        //main stitek
        case Ontology.`cm:mainType` => true
        //twill relation
        case TripleItem.PrefixedUri(Prefix.cmp, x) if x != Ontology.`cmp:_mappedTo`.localName => x.length <= Constraints.maxNameLength
        //dbpedia relation
        case TripleItem.PrefixedUri(Prefix.dbo, x) => x.length <= Constraints.maxNameLength
        //relation without name
        case Ontology.`cm:relatedTo` => true
        //rdfs:label
        case Ontology.`rdfs:label` => true
        //dc:description
        case Ontology.`dc:description` => true
        //labeled description
        case TripleItem.PrefixedUri(Prefix.cmd, x) => x.length <= Constraints.maxNameLength
        //thumbnail
        case Ontology.`cm:thumbnail` => true
        //hidden nodes
        case Ontology.`cm:hiddenBySystem` => true
        //is text box (text boxes are not indexed)
        case Ontology.`cm:isTextBox` => true
        //timestamp for notes
        case Ontology.`cm:timestamp` => true
        //timestamp for notes
        case Ontology.`cm:group` => true
        //creation timestamp for nodes
        case Ontology.`dc:created` => true
        //modified timestamp for nodes
        case Ontology.`dc:modified` => true
        //metadata for notes
        case Ontology.`cm:metadata` => true
        case _ => false
      }
      val isValidSubject = triple.subject match {
        //twill resource
        case TripleItem.PrefixedUri(Prefix.cmo, x) => x.length <= Constraints.maxNameLength
        //twill relation
        case TripleItem.PrefixedUri(Prefix.cmp, x) => x.length <= Constraints.maxNameLength
        //dbpedia resource
        case TripleItem.PrefixedUri(Prefix.dbr, x) => x.length <= Constraints.maxNameLength
        //dbpedia relation
        case TripleItem.PrefixedUri(Prefix.dbo, x) => x.length <= Constraints.maxNameLength
        //labeled description - label only for predicate
        case TripleItem.PrefixedUri(Prefix.cmd, x) => x.length <= Constraints.maxNameLength
        //stitek - label only for predicate
        case TripleItem.PrefixedUri(Prefix.cmt, x) => x.length <= Constraints.maxNameLength
        case _: TripleItem.BlankNode => true
        case _ => true
      }
      val isValidObject = triple.`object` match {
        case x: TripleItem.Uri => x.toEmptyPrefixed.localName.length <= Constraints.maxNameLength
        case TripleItem.Text(x, lang) => lang.forall(_.length <= Constraints.maxNameLength) && (((triple.predicate.toPrefixed().isDescription || triple.predicate == Ontology.`cm:metadata`) && x.length <= Constraints.maxDescriptionLength) || x.length <= Constraints.maxConceptLabelLength)
        case _ => true
      }
      isValidSubject && isValidPredicate && isValidObject
    }

    //    def isValidDescribe: Boolean = triple.predicate match {
    //      case Ontology.`rdf:type` => true
    //      case Ontology.`cm:type` => true
    //      case Ontology.`cm:thumbnail` => true
    //      case Ontology.`rdfs:label` => true
    //      case Ontology.`dc:description` => true
    //      case TripleItem.PrefixedUri(Prefix.cmd, _) => true
    //      case _ => false
    //    }
    //
    //    def toInversedTriple: Option[RdfTriple] = {
    //      val prefixedPredicate = triple.predicate.toPrefixed()
    //      val inversiblePredicate = Some(prefixedPredicate.inverse).filter(_ != prefixedPredicate)
    //      val inversibleObject = Some(triple.`object`).collect {
    //        case x: TripleItem.Uri => x
    //      }
    //      inversiblePredicate.zip(inversibleObject).map {
    //        case (predicate, originalObject) => Triple(originalObject, predicate, triple.subject)
    //      }
    //    }
  }

  sealed trait ResourceFeature

  object ResourceFeature {

    case class Description(description: org.rknown.backend.core.models.data.Description) extends ResourceFeature

    case class Relation(resourceRelation: ResourceRelation[(TripleItem.PrefixedUri, String), TripleItem.PrefixedUri]) extends ResourceFeature

    case class Label(label: TripleItem.Text) extends ResourceFeature

    private[TripleOps] implicit def descToDesc(description: org.rknown.backend.core.models.data.Description): Description = Description(description)

    private[TripleOps] implicit def relToRel(resourceRelation: ResourceRelation[(TripleItem.PrefixedUri, String), TripleItem.PrefixedUri]): Relation = Relation(resourceRelation)

    private[TripleOps] implicit def textToLabel(label: TripleItem.Text): Label = Label(label)

  }

  type ResourceFeaturesMap = collection.Map[TripleItem.PrefixedUri, collection.Set[ResourceFeature]]

  private case class AnnotatedNote(text: TripleItem.Text = TripleItem.Text(""), timestamp: Option[Instant] = None, group: String = "", types: Set[TripleItem.Uri] = Set.empty, metadata: String = "")

  implicit class PimpedTripleSeq(val triples: Iterable[RdfTriple]) extends AnyVal {
    def onlyValid: Iterable[RdfTriple] = triples.view.map(_.toPrefixedUris()).filter(_.isValid)

    def objectResources: Set[TripleItem.PrefixedUri] = {
      val hiddenNodes = collection.mutable.Set.empty[TripleItem.PrefixedUri]
      val `true` = TripleItem.BooleanValue(true)
      onlyValid.view
        .tapEach(x => if ((x.predicate == Ontology.`cm:hiddenBySystem` || x.predicate == Ontology.`cm:isTextBox`) && x.`object` == `true`) x.subject.toOptPrefixed.foreach(hiddenNodes += _))
        .filter(x => x.predicate == Ontology.`cm:type` && x.`object` == Ontology.`cm:RKnownObject`)
        .flatMap(_.subject.toOptPrefixed)
        .toSet -- hiddenNodes
    }

    def toResourceFeatures(includeTwoHopsRelations: Boolean = true): ResourceFeaturesMap = {
      val objects = collection.mutable.Set.empty[TripleItem.PrefixedUri]
      val hmap = collection.mutable.Map.empty[TripleItem.PrefixedUri, collection.mutable.Set[ResourceFeature]]
      val tags = collection.mutable.Map.empty[TripleItem.PrefixedUri, (String, collection.mutable.ListBuffer[TripleItem.PrefixedUri])]
      val notes = collection.mutable.Map.empty[TripleItem.PrefixedUri, (String, collection.mutable.ListBuffer[(TripleItem.PrefixedUri, Either[TripleItem.Text, TripleItem.BlankNode])])]
      val rels = collection.mutable.Map.empty[TripleItem.PrefixedUri, (String, collection.mutable.ListBuffer[(TripleItem.PrefixedUri, TripleItem.PrefixedUri)])]
      val hiddenNodes = collection.mutable.Set.empty[TripleItem.PrefixedUri]
      val nonSemanticNodes = collection.mutable.Set.empty[TripleItem.PrefixedUri]
      val directNotesWithAnnotation = collection.mutable.Map.empty[TripleItem.PrefixedUri, collection.mutable.Set[TripleItem.BlankNode]]
      val annotatedNotes = collection.mutable.Map.empty[TripleItem.BlankNode, AnnotatedNote]
      val nodesWithStags = collection.mutable.Set.empty[TripleItem.PrefixedUri]
      val nodesWithUserTags = collection.mutable.Map.empty[TripleItem.PrefixedUri, collection.mutable.Set[TripleItem.Uri]]

      def add(resource: TripleItem.PrefixedUri, feature: ResourceFeature): Unit = hmap.getOrElseUpdate(resource, collection.mutable.Set.empty) += feature

      def addTo[T](amap: collection.mutable.Map[TripleItem.PrefixedUri, (String, collection.mutable.ListBuffer[T])], that: TripleItem.PrefixedUri, label: Option[String] = None, resource: Option[T] = None): Unit = {
        val (_, resources) = amap.getOrElseUpdate(that, "" -> collection.mutable.ListBuffer.empty)
        for (label <- label) amap.put(that, label -> resources)
        for (resource <- resource) resources += resource
      }

      /*def addTag(tag: TripleItem.PrefixedUri, label: Option[String] = None, resource: Option[TripleItem.PrefixedUri] = None): Unit = {
        val (_, resources) = tags.getOrElseUpdate(tag, "" -> collection.mutable.ListBuffer.empty)
        for (label <- label) tags.put(tag, label -> resources)
        for (resource <- resource) resources += resource
      }*/

      def addNote(subjectWithUri: SubjectWithUri, resourceBody: Option[(TripleItem.PrefixedUri, Either[TripleItem.Text, TripleItem.BlankNode])] = None): Unit = {
        val noteUri = subjectWithUri.uri.toPrefixed()
        val (_, resources) = notes.getOrElseUpdate(noteUri, "" -> collection.mutable.ListBuffer.empty)
        for (label <- subjectWithUri.label) notes.put(noteUri, label -> resources)
        for (x <- resourceBody) {
          resources += x
        }
      }

      /*def addRel(rel: TripleItem.PrefixedUri, label: Option[String] = None, pair: Option[ResourceRelation.WithRelation[TripleItem.PrefixedUri, TripleItem.PrefixedUri]] = None): Unit = {
        val (_, pairs) = rels.getOrElseUpdate(rel, "" -> collection.mutable.ListBuffer.empty)
        for (label <- label) rels.put(rel, label -> pairs)
        for (pair <- pair) pairs += pair
      }*/

      for (triple <- triples) {
        val s = triple.subject.toPrefixedIfUri()
        val p = triple.predicate.toPrefixed()
        triple.`object`.toPrefixedIfUri() match {
          case o: TripleItem.PrefixedUri =>
            s match {
              case s: TripleItem.PrefixedUri =>
                if (p.isDirectRelation) {
                  addTo(rels, p, resource = Some(s -> o))
                } else if (o.isTag || o.isSemanticTag) {
                  addTo(tags, o, resource = Some(s))
                } else if (p == Ontology.`cm:thumbnail`) {
                  add(s, Note.Image(o.toLongUri.label))
                } else if (p == Ontology.`cm:type` && o == Ontology.`cm:RKnownObject`) {
                  objects += s
                }
              case s: TripleItem.BlankNode =>
                if (p == Ontology.`rdf:type`) {
                  annotatedNotes.updateWith(s)(_.orElse(Some(AnnotatedNote())).map(x => x.copy(types = x.types + o)))
                }
              case _ =>
            }
          case o: TripleItem.Text =>
            s match {
              case s: TripleItem.PrefixedUri =>
                if (p.isDataProperty) {
                  addNote(SubjectWithUri(p), resourceBody = Some(s -> Left(o)))
                } else if (p == Ontology.`dc:description`) {
                  add(s, Note.Text(None, o.value, o.lang, None, Set()))
                } else if (p == Ontology.`rdfs:label`) {
                  if (s.isDataProperty) {
                    addNote(SubjectWithUri(s, Some(o.value)))
                  } else if (s.isTag || s.isSemanticTag) {
                    addTo(tags, s, label = Some(o.value))
                  } else if (s.isDirectRelation) {
                    addTo(rels, s, label = Some(o.value))
                  } else {
                    add(s, o)
                  }
                }
              case s: TripleItem.BlankNode =>
                if (p == Ontology.`dc:description`) {
                  annotatedNotes.updateWith(s)(_.orElse(Some(AnnotatedNote())).map(_.copy(text = o)))
                } else if (p == Ontology.`cm:group`) {
                  annotatedNotes.updateWith(s)(_.orElse(Some(AnnotatedNote())).map(_.copy(group = o.value)))
                } else if (p == Ontology.`cm:metadata`) {
                  annotatedNotes.updateWith(s)(_.orElse(Some(AnnotatedNote())).map(_.copy(metadata = o.value)))
                }
              case _ =>
            }
          case o: TripleItem.BlankNode =>
            s match {
              case s: TripleItem.PrefixedUri =>
                if (p.isDataProperty) {
                  addNote(SubjectWithUri(p), resourceBody = Some(s -> Right(o)))
                } else if (p == Ontology.`dc:description`) {
                  directNotesWithAnnotation.getOrElseUpdate(s, collection.mutable.Set.empty) += o
                }
              case _ =>
            }
          case TripleItem.BooleanValue(true) =>
            s match {
              case s: TripleItem.PrefixedUri =>
                if (p == Ontology.`cm:hiddenBySystem`) {
                  hiddenNodes += s
                } else if (p == Ontology.`cm:isTextBox`) {
                  nonSemanticNodes += s
                }
              case _ =>
            }
          case o: TripleItem.Number => s match {
            case s: TripleItem.BlankNode =>
              if (p == Ontology.`cm:timestamp`) {
                annotatedNotes.updateWith(s)(_.orElse(Some(AnnotatedNote())).map(_.copy(timestamp = Some(Instant.ofEpochSecond(o.toLong)))))
              }
            case s: TripleItem.PrefixedUri =>
              if (p == Ontology.`dc:created`) {
                add(s, Metadata.CreatedAt(Instant.ofEpochSecond(o.toLong)))
              } else if (p == Ontology.`dc:modified`) {
                add(s, Metadata.LastModified(Instant.ofEpochSecond(o.toLong)))
              }
            case _ =>
          }
          case _ =>
        }
      }
      //Tags adding
      for {
        (tagUri, (label, resources)) <- tags.iterator
        resource <- resources
      } {
        val tag = if (tagUri.isSemanticTag) {
          nodesWithStags += resource
          Tag.Semantic(label)
        } else {
          nodesWithUserTags.getOrElseUpdate(resource, collection.mutable.Set.empty) += tagUri
          Tag.WithUri(label, tagUri)
        }
        add(resource, tag)
      }
      //add notes with URI
      for {
        (noteUri, (noteLabel, resources)) <- notes.iterator
        (resource, body) <- resources
        text <- body.fold(x => Some(AnnotatedNote(text = x)), annotatedNotes.get) if !text.types(Ontology.`cm:RKnownNote/NonIndexable`)
      } {
        add(resource, Note.Text(Some(SubjectWithUri(noteUri, if (noteLabel.isEmpty) None else Some(noteLabel))), text.text.value, text.text.lang, text.timestamp, Set(text.metadata).filter(_.nonEmpty)))
      }
      //add direct notes dc:description
      for {
        (s, notes) <- directNotesWithAnnotation
        text <- notes.iterator.flatMap(annotatedNotes.get) if !text.types(Ontology.`cm:RKnownNote/NonIndexable`)
      } {
        if (text.types(Ontology.`cm:RKnownNote/Status`)) {
          add(s, Status(text.text.value, text.group, text.timestamp, Set(text.metadata).filter(_.nonEmpty)))
        } else {
          add(s, Note.Text(None, text.text.value, text.text.lang, text.timestamp, Set(text.metadata).filter(_.nonEmpty)))
        }
      }
      //add direct relations to hmap and create transparent relation hmap A -> B -> C <- D
      //if B and C are hidden then A -> D, D -> A direct paths are created
      val transparentRels = collection.mutable.Map.empty[TripleItem.PrefixedUri, collection.mutable.Set[TripleItem.PrefixedUri]]
      for {
        (relUri, (relLabel, pairs)) <- rels
        (source, target) <- pairs if objects(source) && objects(target) && source != target && !hiddenNodes(source) && !hiddenNodes(target)
      } {
        val sourceIsNotSemantic = nonSemanticNodes(source)
        val targetIsNotSemantic = nonSemanticNodes(target)
        if (sourceIsNotSemantic || targetIsNotSemantic) {
          if (sourceIsNotSemantic) transparentRels.getOrElseUpdate(source, collection.mutable.Set.empty) += target
          if (targetIsNotSemantic) transparentRels.getOrElseUpdate(target, collection.mutable.Set.empty) += source
        } else {
          if (relLabel.isEmpty) {
            add(source, ResourceRelation.DirectNonRelation(target))
            add(target, ResourceRelation.InversedNonRelation(source))
          } else {
            add(source, ResourceRelation.Direct(relUri -> relLabel, target))
            add(target, ResourceRelation.Inversed(relUri -> relLabel, source))
          }
        }
      }
      //filter out all hidden and non-semantic nodes
      hmap.filterInPlace { (resource, data) =>
        val isValid = !hiddenNodes(resource) && !nonSemanticNodes(resource) && objects(resource)
        if (isValid && !nodesWithStags(resource)) {
          //resolve stags for old maps without stags
          data += resource.resolveSemanticTag(nodesWithUserTags.getOrElse(resource, Set.empty))
        }
        isValid
      }
      //add two hops relation paths: A -> B -> C = A => C
      if (includeTwoHopsRelations) {
        val twoHopsRelations = (for {
          resource <- objects
          targetResources = hmap.get(resource).iterator.flatten.collect {
            case ResourceFeature.Relation(relation) => relation.target
          }.toSet
          hop2TargetResource <- targetResources.flatMap(targetResource => hmap.get(targetResource).iterator.flatten.collect {
            case ResourceFeature.Relation(relation) => relation.target
          }) if resource != hop2TargetResource && !targetResources(hop2TargetResource)
          rel <- Iterator(resource -> ResourceRelation.TwoHopsRelation(hop2TargetResource))
        } yield {
          rel
        }).toSet
        twoHopsRelations.foreach(x => hmap.get(x._1).foreach(_.add(x._2)))
      }
      //create direct paths from transparent paths
      while (transparentRels.nonEmpty) {
        val (source, targets) = transparentRels.head
        transparentRels -= source
        while (targets.nonEmpty) {
          val target1 = targets.head
          targets -= target1
          for (target2 <- targets if target1 != target2) {
            val target1IsNotSemantic = nonSemanticNodes(target1)
            val target2IsNotSemantic = nonSemanticNodes(target2)
            if (target1IsNotSemantic || target2IsNotSemantic) {
              if (target1IsNotSemantic) transparentRels.get(target1).foreach(_ += target2)
              if (target2IsNotSemantic) transparentRels.get(target2).foreach(_ += target1)
            } else {
              add(target1, ResourceRelation.TransparentRelation(target2))
              add(target2, ResourceRelation.TransparentRelation(target1))
            }
          }
        }
      }
      //add graph relation to all object nodes
      //      val graphUri = Prefix.cmdg :+ graphId.name
      //      hmap.getOrElseUpdate(graphUri, collection.mutable.Set.empty) ++= objects.iterator.filter(hmap.contains).map(uri => ResourceRelation.DirectNonRelation(uri))
      //      hmap.valuesIterator.foreach(_ += ResourceRelation.InversedNonRelation(graphUri))
      hmap
    }
  }
}
