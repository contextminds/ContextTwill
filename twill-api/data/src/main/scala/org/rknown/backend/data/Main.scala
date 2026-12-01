package org.rknown.backend.data

import org.apache.pekko
import org.apache.pekko.Done
import org.apache.pekko.actor.CoordinatedShutdown
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.{ActorSystem, Behavior}
import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.core.pekko.ExecutionContexts
import org.rknown.backend.core.pekko.actor.{ActorBuilder, AsyncActorBuilder, MemoryDebugging}
import org.rknown.backend.core.http.client.{ConnectionPoolBuilder, ExclusiveConnectionPool}
import org.rknown.backend.core.models.data.TripleOps.{PimpedTripleSeq, ResourceFeature}
import org.rknown.backend.core.pekko.ExecutionContexts.Background
import org.rknown.backend.core.proto.{Grpc, TraceableClient}
import org.rknown.backend.core.protobuf.services.{DataServicePowerApi, DataServicePowerApiHandler, MlServiceClient}
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import org.rknown.backend.core.util.{FutureOps, PrettyPrinters}
import org.rknown.backend.core.{Conf, protobuf}
import org.rknown.backend.data.fulltext.Fulltext
import org.rknown.backend.data.fulltext.Fulltext.ESFulltext
import org.rknown.backend.data.ml.MLService
import org.rknown.backend.data.repository.ImmutableModelOps.PimpedImmutableModel
import org.rknown.backend.data.repository.index.{DirectRelationIndex, GraphIndex, GraphResourcesIndex, ResourceIndex}
import org.rknown.backend.data.repository.persistent._
import org.rknown.backend.sql.SQLDatabase
import org.rknown.backend.sql.postgresql.{PgDatabase, PgSettings}

import java.io.File
import java.util.concurrent.ForkJoinPool.ForkJoinWorkerThreadFactory
import java.util.concurrent.{ForkJoinPool, ForkJoinWorkerThread}
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.concurrent.{Await, ExecutionContext, ExecutionContextExecutorService, Future}
import scala.language.postfixOps
import scala.util.{Success, Try}

/**
  * Created by Vaclav Zeman on 1. 9. 2017.
  */
object Main {

  lazy val cacheReindex: Boolean = {
    Try(Conf[String](confPrefix + ".cache-reindex").value.toBoolean).getOrElse {
      val file = Conf[File](confPrefix + ".cache-reindex").value
      try {
        file.exists()
      } finally {
        file.delete()
      }
    }
  }

  private def checkFulltextReindex(): Boolean = {
    Try(Conf[String](confPrefix + ".fulltext-reindex").value.toBoolean).getOrElse {
      val file = Conf[File](confPrefix + ".fulltext-reindex").value
      try {
        file.exists()
      } finally {
        file.delete()
      }
    }
  }

  private def checkMlReindex(): Boolean = {
    Try(Conf[String](confPrefix + ".ml-reindex").value.toBoolean).getOrElse {
      val file = Conf[File](confPrefix + ".ml-reindex").value
      try {
        file.exists()
      } finally {
        file.delete()
      }
    }
  }

  private def fetchMemory(): Long = {
    Runtime.getRuntime.gc()
    Runtime.getRuntime.totalMemory() - Runtime.getRuntime.freeMemory()
  }

  private def index(_fulltext: ESFulltext)(implicit materializer: Materializer, resourceIndex: ResourceIndex, graphResourcesIndex: GraphResourcesIndex, directRelationIndex: DirectRelationIndex): Future[Unit] = {
    val fulltextReindex = checkFulltextReindex()
    val mlReindex = checkMlReindex()
    if (cacheReindex || fulltextReindex || mlReindex) {
      implicit val ec: ExecutionContextExecutorService = ExecutionContext.fromExecutorService(new ForkJoinPool(Runtime.getRuntime.availableProcessors, new ForkJoinWorkerThreadFactory {
        private class MyForkJoinWorkerThread(pool: ForkJoinPool) extends ForkJoinWorkerThread(pool) {
          setContextClassLoader(Thread.currentThread.getContextClassLoader)
        }

        def newThread(pool: ForkJoinPool): ForkJoinWorkerThread = new MyForkJoinWorkerThread(pool)
      }, null, false))
      val cacheIndexing = if (cacheReindex) {
        implicit val fulltext: Fulltext = Fulltext.NoFulltext
        println(s"Maps to index: ${PersistentGraphRepository.getAll.size}")
        Source.fromIterator(() => PersistentGraphRepository.getAll)
          .grouped(10000)
          .runFoldAsync(0 -> 0) { case ((success, failed), group) =>
            val start = System.currentTimeMillis()
            Source(group).mapAsyncUnordered(32)(graphItem =>
              PersistentGraphRepository.getModel(graphItem).flatMap(_.model).map { model =>
                GraphIndex.put(graphItem.idNumber, graphItem)
                resourceIndex.addModel(graphItem.id, model, None, waitForFulltextIndexing = false).map(_ => true)
              }.getOrElse(Future.successful(true)).logFailed().recover(_ => false)
            ).runFold(0)((c, yes) => if (yes) c + 1 else c).logFailed().recover(_ => 0).flatMap { c =>
              val start2 = System.currentTimeMillis()
              GraphIndex.checkLifetime(1 millisecond)
              val f1 = resourceIndex.checkLifetime(1 millisecond).logFailed()
              val f2 = graphResourcesIndex.checkLifetime(1 millisecond).logFailed()
              f1.transformWith(_ => f2).transform { _ =>
                val mem = fetchMemory()
                val totalSuccess = success + c
                val totalFailed = failed + (group.length - c)
                println(s"Indexed $totalSuccess (failed: $totalFailed) in ${start2 - start}ms and persisted in ${System.currentTimeMillis() - start2} ms, ${PrettyPrinters.prettyByteSize(mem)}")
                Success(totalSuccess -> totalFailed)
              }
            }
          }.flatMap { case (total, failed) =>
            Thread.sleep(5)
            val start = System.currentTimeMillis()
            GraphIndex.checkLifetime(1 millisecond)
            val f1 = resourceIndex.checkLifetime(1 millisecond).logFailed()
            val f2 = directRelationIndex.checkLifetime(1 millisecond).logFailed()
            val f3 = graphResourcesIndex.checkLifetime(1 millisecond).logFailed()
            f1.transformWith(_ => f2).transformWith(_ => f3).transform { _ =>
              val mem = fetchMemory()
              println(s"Indexed $total (failed: $failed) and persisted in ${System.currentTimeMillis() - start} ms, ${PrettyPrinters.prettyByteSize(mem)}")
              println(s"Indexing done: $total")
              Success(())
            }
          }
      } else {
        Future.successful(())
      }
      cacheIndexing.flatMap { _ =>
        if (fulltextReindex) {
          _fulltext.clearLabels().flatMap { _ =>
            if (mlReindex) {
              println("Resource ML indexing started.")
              _fulltext.clearEmbeddings().map(_ => _fulltext)
            } else {
              Future.successful(_fulltext.withMl(new MLService.Empty()))
            }
          }.flatMap { _fulltext =>
            val cache = collection.mutable.Set.empty[TripleItem.PrefixedUri]
            Source.fromIterator(() =>
              (for {
                graphItem <- PersistentGraphRepository.getAll
                model <- PersistentGraphRepository.getModel(graphItem).iterator
                x <- model.triplesIterable.onlyValid.toResourceFeatures().iterator.filter { case (_, features) =>
                  features.exists(_.isInstanceOf[ResourceFeature.Label])
                }.map(_._1).filter(!cache(_)).tapEach(cache.addOne)
              } yield {
                x
              }).grouped(1000)
            ).throttle(1, 3 seconds).runFoldAsync(0) { case (i, x) =>
              val time1 = System.currentTimeMillis()
              _fulltext.save(x, forced = false).logFailed().transformWith { _ =>
                val time2 = System.currentTimeMillis()
                GraphIndex.checkLifetime(1 minute)
                val f1 = resourceIndex.checkLifetime(1 minute).logFailed()
                val f2 = graphResourcesIndex.checkLifetime(1 minute).logFailed()
                f1.transformWith(_ => f2).transform { _ =>
                  val mem = fetchMemory()
                  println(s"Indexed resources to ES: ${(i * 1000) + x.length}, fulltext saving: ${time2 - time1} ms, cleanup: ${System.currentTimeMillis() - time2} ms, ${PrettyPrinters.prettyByteSize(mem)}")
                  Success(i + 1)
                }
              }
            }.logFailed().transform { _ =>
              println("Resource fulltext indexing done.")
              _fulltext.flush()
              Success(())
            }
          }
        } else {
          Future.successful(())
        }
      }.tapTry(_ => ec.shutdown())
    } else {
      Future.successful(())
    }
  }

  private def startPersistingCron()(implicit ec: ExecutionContext, system: ActorSystem[_], resourceIndex: ResourceIndex, directRelationIndex: DirectRelationIndex, graphResourcesIndex: GraphResourcesIndex): Unit = {
    pekko.pattern.after(1 hour)(Future {
      GraphIndex.checkLifetime(2 hours)
      val f1 = resourceIndex.checkLifetime(2 hours)
      val f2 = directRelationIndex.checkLifetime(2 hours)
      val f3 = graphResourcesIndex.checkLifetime(2 hours)
      FutureOps.waitForAll(f1, f2, f3)
    }.flatten).logFailed().onComplete(_ => startPersistingCron())
  }

  def createService()(implicit ecs: ExecutionContexts, system: ActorSystem[_], actorBuilder: ActorBuilder, db: PgDatabase, asyncActorBuilder: AsyncActorBuilder, mlServiceClient: MlServiceClient): Future[(DataServicePowerApi, ResourceIndex, GraphResourcesIndex)] = {
    implicit val ec: ExecutionContext = ecs[Background]
    val fulltextEndpoint = Conf[String]("cm.fulltext-endpoint").value
    val esWriter = ExclusiveConnectionPool[ElasticSearchWriter](ConnectionPoolBuilder(fulltextEndpoint).withSettings(_.withMaxConnections(1)).withComputedMaxOpenRequests)
    val esReader = ExclusiveConnectionPool[ElasticSearchReader](
      ConnectionPoolBuilder(fulltextEndpoint).withComputedMaxOpenRequests,
      //ExclusiveConnectionPool.MaxOpenRequestsStrategy(128)
      ExclusiveConnectionPool.MaxRequestDurationStrategy(6 seconds)
    )
    val esBulkRequestor = actorBuilder.spawn(Fulltext.bulkRequestor(esWriter.unsafeRequestor), "es-bulk-requestor")
    val kvFlushTimeout = Conf[FiniteDuration]("cm.data.repository.kv-flush-timeout").value
    val kvBufferSize = Conf[Int]("cm.data.repository.kv-buffer-size").value
    val indexes = for {
      _ <- Fulltext.ensureIndexes(esWriter.unsafeRequestor)
      labelsRepository <- LabelsRepository(kvBufferSize, kvFlushTimeout)
      graphResourcesRepository <- GraphResourcesRepository(kvBufferSize, kvFlushTimeout)
      resourceGraphsRepository <- ResourceGraphsRepository(kvBufferSize, kvFlushTimeout)
      resourceGraphsDataRepository <- ResourceGraphsDataRepository(kvBufferSize, kvFlushTimeout)
    } yield {
      var _lookup: Option[TripleItem.PrefixedUri => TripleItem.PrefixedUri] = None

      def lookup(uri: TripleItem.PrefixedUri): TripleItem.PrefixedUri = _lookup.map(_(uri)).getOrElse(uri)

      implicit val directRelationIndex: DirectRelationIndex = new DirectRelationIndex(labelsRepository, lookup)
      implicit val graphResourcesIndex: GraphResourcesIndex = new GraphResourcesIndex(graphResourcesRepository, directRelationIndex, lookup)
      implicit val resourceIndex: ResourceIndex = new ResourceIndex(labelsRepository, resourceGraphsRepository, resourceGraphsDataRepository, graphResourcesIndex)
      _lookup = Some(resourceIndex.lookup)

      CoordinatedShutdown(system).addTask(CoordinatedShutdown.PhaseBeforeServiceUnbind, "data cleaning") { () =>
        Future {
          println("Data cleaning started.")
          val res1 = resourceIndex.checkLifetime(1 millisecond)
          val res2 = directRelationIndex.checkLifetime(1 millisecond)
          val res3 = graphResourcesIndex.checkLifetime(1 millisecond)
          FutureOps.waitForAll(res1, res2, res3).logFailed().map { _ =>
            println("Data cleaning done.")
            Done
          }
        }.flatten
      }

      implicit val mlService: MLService = new MLService.Grpc(mlServiceClient)
      implicit val _fulltext: ESFulltext = new Fulltext.ESFulltext(esWriter.unsafeRequestor, esBulkRequestor)
      index(_fulltext).logFailed().onComplete(_ => startPersistingCron())
      (new Service(esReader), resourceIndex, graphResourcesIndex)
    }
    indexes
  }

  def behavior(onStarted: Future[(ResourceIndex, GraphResourcesIndex)] => Unit): Behavior[Grpc.Command] = {
    Behaviors.setup[Grpc.Command] { context =>
      implicit val _system: ActorSystem[_] = context.system
      implicit val ecs: ExecutionContexts = new ExecutionContexts(_system.dispatchers)
      implicit val ec: ExecutionContext = ecs[Background]
      implicit val asyncActorBuilder: AsyncActorBuilder = AsyncActorBuilder(context.spawn(AsyncActorBuilder.spawner, "spawner"))
      implicit val actorBuilder: ActorBuilder = ActorBuilder(context)
      implicit val db: PgDatabase = Await.result(SQLDatabase.create(PgSettings), 1.minute)
      implicit val mlServiceClient: MlServiceClient = TraceableClient(protobuf.services.MlServiceClient(Grpc.conf("ml")))
      val indexes = createService().map { x =>
        MemoryDebugging.start()
        Grpc(context.self, DataServicePowerApiHandler(x._1), Grpc.GrpcSettings.fromSettings).bind()
        x._2 -> x._3
      }
      indexes.logFailed().failed.foreach(_ => context.self ! Grpc.Command.Stop)
      Behaviors.receiveMessage[Grpc.Command] {
        case Grpc.Command.Stop =>
          CoordinatedShutdown(context.system).run(CoordinatedShutdown.UnknownReason)
          Behaviors.same
        case Grpc.Command.Started(_) =>
          onStarted(indexes)
          Behaviors.same
      }
    }
  }

  def main(args: Array[String]): Unit = {
    //implicit val ec: ExecutionContext = ExecutionContext.fromExecutor((runnable: Runnable) => new Thread(runnable).start())
    val system = ActorSystem[Grpc.Command](behavior(_ => ()), "TwillData")
    Grpc.stopOnPress(system)
  }

}
