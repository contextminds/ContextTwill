package org.rknown.backend.data.operations.persistent

import org.apache.commons.io.FileUtils
import org.apache.pekko
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.Conf
import org.rknown.backend.core.pekko.ExecutionContexts
import org.rknown.backend.data.confPrefix
import org.rknown.backend.data.fulltext.Fulltext
import org.rknown.backend.data.operations.UpdateOps

import java.io.File
import scala.concurrent.duration._
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 10. 9. 2018.
  */
class DefaultUpdateOps private[operations](implicit ec: ExecutionContext, system: ActorSystem[_], ecs: ExecutionContexts, fulltext: Fulltext) extends UpdateOps {

  private implicit val timeout: Timeout = 5 seconds

  private lazy val backupFolder = {
    val file = new File(Conf[String]("cm.backup.dir").value)
    if (!file.isDirectory) {
      file.mkdirs()
    }
    file
  }

  private def backup(): Unit = {
    FileUtils.copyDirectory(new File(Conf[String](confPrefix + ".repository.dir").value), new File(backupFolder, "db"))
  }

  def update: Future[Boolean] = pekko.pattern.after(2 minutes)(Future.successful(true))
//    println("backup start")
//    backup()
//    println("backup end")
//    val graphNames = collection.mutable.Map.empty[Int, String]
//    println("loading names")
//    Await.result(FileIO.fromPath(new File(backupFolder, "graphNames.txt").toPath)
//      .via(NDJsonMarshaller.jsonFlowDecoder[(Long, String)])
//      .runForeach(x => graphNames.put(x._1.toInt, x._2))
//      .logFailed(), Duration.Inf)
//    println(s"names loaded: ${graphNames.size}")
//    var i = 0
//    for {
//      graphItem <- PersistentGraphRepository.getAll
//      id <- graphItem.id.toNumber.map(_.number.toInt).iterator
//      name <- graphNames.get(id).iterator
//    } {
//      PersistentGraphRepository.saveGraph(graphItem.withName(name))
//      i += 1
//      if (i % 1000 == 0) println(s"resaved graphs with name: $i")
//    }
//    println(s"total resaved graphs with name: $i")
//    true
    //        .runForeach(println)
    //true
    //TODO no duplicit URis, create SET of saved resources
    /*val cache = collection.mutable.Set.empty[TripleItem.PrefixedUri]
    Source.fromIterator(() =>
      (for {
        graphItem <- PersistentGraphRepository.getAll
        model <- PersistentGraphRepository.getModel(graphItem).iterator
        x <- model.triplesIterable.onlyValid.toResourceFeatures.iterator.filter { case (_, features) =>
          features.exists(_.isInstanceOf[ResourceFeature.Label])
        }.map(_._1).filter(!cache(_)).tapEach(cache.addOne)
      } yield {
        x
      }).grouped(1000)
    ).throttle(1, 1 seconds).zipWithIndex.runForeach { case (x, i) =>
      fulltext.save(x)
      println(s"Indexed resources: ${(i * 1000) + x.length}")
    }.map { _ =>
      println("Resource indexing done.")
      true
    }*/
    //backup()
    /*val source = Source.fromFile(new File(backupFolder, "emailToIdMapping.txt"), "UTF-8")
    val emailMapper = try {
      source.getLines().map(_.split(" ---- ")).map(x => x(0) -> x(1)).toMap
    } finally {
      source.close()
    }
    var i = 0
    var g = 0
    for (userFolder <- new File(backupFolder, "db").listFiles().iterator.filter(_.isDirectory)) {
      for (graphMetaFile <- userFolder.listFiles().iterator.filter(_.getName.endsWith(".meta"))) {
        val graphId = Id.Name(graphMetaFile.getName.stripSuffix(".meta"))
        val graphItem = getGraph(graphMetaFile, graphId)
        emailMapper.get(graphItem.owner.name) match {
          case Some(id) =>
            val idOwner = Id.Name(id)
            Await.result(repository.createOrUpdateGraph(graphItem.copy()(graphItem.isPrivate, idOwner, graphItem.viewers)), Duration.Inf)
            val oldGraphData = new File(userFolder, graphId.name + ".ttl")
            if (oldGraphData.isFile) {
              val model = useFileStream(new FileInputStream(oldGraphData), true)(new BufferedInputStream(_)) { bis =>
                val data = Iterator.continually(bis.read()).takeWhile(_ != -1).map(_.toByte).toArray
                ImmutableModel(RdfMediaTypes.`text/turtle`, data).model.get
              }
              PersistentGraphRepository.saveModel(idOwner, graphId, model)
            }
          case None => println(s"Id not found for email address: ${graphItem.owner.name}")
        }
        g += 1
        println(s"graphs resaved: $g")
      }
      i += 1
      println(s"user folders processed: $i")
    }*/
    /*var i = 0
    val labels = (for {
      graphItem <- PersistentGraphRepository.getAll.view
      model <- PersistentGraphRepository.getModel(Id.Email(graphItem.owner), graphItem.id).toIterator
      triple <- model.triplesIterator if triple.predicate.isLabel && triple.subject.isObjectResource && !triple.subject.isDbpedia
    } yield {
      (triple.subject.toPrefixed, triple.`object`) match {
        case (s: TripleItem.PrefixedUri, o: TripleItem.Text) => Some(s -> o)
        case _ => None
      }
    }).flatten.distinctBy(_._1).toVector
    for ((s, o) <- labels) {
      Await.result(Fulltext.save(s, o).logFailed(), 10 seconds)
      i += 1
      if (i % 100 == 0) println("...update labels: " + i + " of " + labels.length)
    }
    println("Updated labels: " + i)
    true*/
//  }.logFailed()

}