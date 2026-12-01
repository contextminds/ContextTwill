package org.rknown.backend.core.rdf.query

import org.rknown.backend.core.rdf.Triple.RdfTriple
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.rdf.query.TriplePattern.Variable
import org.rknown.backend.core.util.IterableOps.PimpedIterableOnce

import scala.annotation.tailrec

object TriplesPatternMatcher {

  private sealed trait Index {
    def addTriple(items: Seq[(Variable, TripleItem)], indexedVariables: Set[Variable]): Unit

    def projections(prevProjection: Projection, indexedVariables: Seq[Variable]): Iterator[Projection]
  }

  private class HMapIndex extends Index {
    val index = collection.mutable.Map.empty[TripleItem, Index]

    def addTriple(items: Seq[(Variable, TripleItem)], indexedVariables: Set[Variable]): Unit = {
      items match {
        case Seq((mainVariable, mainItem), tail@_*) =>
          val newIndexedVariables = indexedVariables - mainVariable
          index.getOrElseUpdate(mainItem, Index(tail, newIndexedVariables)).addTriple(tail, newIndexedVariables)
        case _ =>
      }
    }

    def projections(prevProjection: Projection, indexedVariables: Seq[Variable]): Iterator[Projection] = {
      indexedVariables match {
        case Seq(head, tail@_*) => prevProjection.get(head).flatMap(index.get) match {
          case Some(index) => index.projections(prevProjection, tail)
          case None => Iterator.empty
        }
        case _ => Iterator.empty
      }
    }
  }

  private class MappedLeaves extends Index {
    private val index = collection.mutable.Set.empty[TripleItem]

    def addTriple(items: Seq[(Variable, TripleItem)], indexedVariables: Set[Variable]): Unit = items.headOption.map(_._2).foreach(index += _)

    def projections(prevProjection: Projection, indexedVariables: Seq[Variable]): Iterator[Projection] = {
      if (indexedVariables.headOption.flatMap(prevProjection.get).exists(index)) Iterator(prevProjection) else Iterator.empty
    }
  }

  private class Tail extends Index {
    private val index = collection.mutable.ArrayBuffer.empty[Seq[TripleItem]]

    def addTriple(items: Seq[(Variable, TripleItem)], indexedVariables: Set[Variable]): Unit = index += items.map(_._2)

    def projections(prevProjection: Projection, indexedVariables: Seq[Variable]): Iterator[Projection] = {
      index.iterator.map(indexedVariables.iterator.zip(_).foldLeft(prevProjection) { case (res, (variable, item)) =>
        res + (variable -> item)
      })
    }
  }

  private object Empty extends Index {
    def addTriple(items: Seq[(Variable, TripleItem)], indexedVariables: Set[Variable]): Unit = {}

    def projections(prevProjection: Projection, indexedVariables: Seq[Variable]): Iterator[Projection] = Iterator(prevProjection)
  }

  private object Index {
    def apply(items: Seq[(Variable, TripleItem)], indexedVariables: Set[Variable]): Index = {
      if (items.length == 1 && indexedVariables.size == 1) {
        new MappedLeaves
      } else if (items.nonEmpty && indexedVariables.isEmpty) {
        new Tail
      } else if (items.isEmpty) {
        Empty
      } else {
        new HMapIndex
      }
    }
  }

  private class Projector(val pattern: TriplePattern, prevMappedVariables: Seq[Variable]) {
    private val prevMappedVariablesSet = prevMappedVariables.toSet
    private val indexedVariables = prevMappedVariables ++ pattern.resourcePatterns.collect {
      case x: Variable if !prevMappedVariablesSet(x) => x
    }

    private val index = if (prevMappedVariables.isEmpty) {
      new Tail
    } else if (prevMappedVariables.length == 1 && pattern.variables.size == 1) {
      new MappedLeaves
    } else {
      new HMapIndex
    }

    def tryToAdd(triple: RdfTriple): Unit = if (pattern.matchTriple(triple)) {
      val mapped = pattern.mappedVariables(triple)
      index.addTriple(indexedVariables.map(x => x -> mapped(x)), prevMappedVariablesSet)
    }

    def projections: Iterator[Projection] = index.projections(Map.empty, indexedVariables)

    def projections(prevProjections: Iterator[Projection]): Iterator[Projection] = {
      prevProjections.flatMap(index.projections(_, indexedVariables))
    }
  }

  private def buildProjectors(patterns: Set[TriplePattern]): Seq[Projector] = {
    val variablesCardinalities = patterns.iterator.flatMap(_.variables).countDistinct.toMap

    @tailrec
    def addedProjectors(mappedVariables: Set[Variable], patterns: Set[TriplePattern], projectors: Vector[Projector]): Seq[Projector] = {
      if (patterns.isEmpty) {
        projectors
      } else {
        val bestPattern = patterns.maxBy { pattern =>
          val intersections = mappedVariables.count(pattern.variables)
          intersections -> pattern.variables.iterator.filter(!mappedVariables(_)).map(variablesCardinalities).sum
        }
        addedProjectors(mappedVariables ++ bestPattern.variables, patterns - bestPattern, projectors :+ new Projector(bestPattern, bestPattern.variables.intersect(mappedVariables).toSeq))
      }
    }

    addedProjectors(Set.empty, patterns, Vector.empty)
  }

  implicit class PimpedTriples(val triples: Iterable[RdfTriple]) extends AnyVal {
    def patterns(pattern: TriplePattern, patterns: TriplePattern*): Iterator[Projection] = {
      val mergedPatterns = (pattern +: patterns).toSet
      val projectors = buildProjectors(mergedPatterns)
      for {
        triple <- triples
        projector <- projectors
      } {
        projector.tryToAdd(triple)
      }
      projectors.foldLeft(Option.empty[Iterator[Projection]])((res, projector) => res match {
        case Some(it) => Some(projector.projections(it))
        case None => Some(projector.projections)
      }).getOrElse(Iterator.empty)
    }
  }

  implicit class PimpedProjection(val mapped: Projection) extends AnyVal {
    def as[T](implicit reader: PatternsReader[T]): T = reader.read(mapped)
  }

  /*def main(args: Array[String]): Unit = {
    val bytes = Files.readAllBytes(Paths.get("/home/propan/Projects/rknown/rknown-backend/data/src/test/resources/data.ttl"))
    bytes.triples(Lang.TURTLE).patterns(
      Pattern(?('a'), TripleItem.Uri("http://rknown.com/type"), TripleItem.Uri("http://rknown.com/RKnownObject")),
      Pattern(?('a'), TripleItem.Uri("http://www.w3.org/2000/01/rdf-schema#label"), ?('b'))
    ).foreach(println)
  }*/

}
