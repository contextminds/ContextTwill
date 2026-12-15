package org.rknown.backend.api

import com.typesafe.scalalogging.Logger
import org.apache.pekko.Done
import org.apache.pekko.actor.CoordinatedShutdown
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.http.scaladsl.model.headers.`Accept-Language`
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.{RequestContext, Route}
import org.apache.pekko.util.Timeout
import org.rknown.backend
import org.rknown.backend.api.actor.{Confirm, UserSessions}
import org.rknown.backend.api.models.{Actors, GraphsRevisions, Services}
import org.rknown.backend.api.operations.OpsBuilder._
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.service._
import org.rknown.backend.api.utils.CustomDirectives.authenticateWithTokenOrCookie
import org.rknown.backend.api.utils.Doc2pdfService.ConversionStrategy
import org.rknown.backend.api.utils._
import org.rknown.backend.api.utils.doc2pdf._
import org.rknown.backend.core.email.Email
import org.rknown.backend.core.http.util.BasicDirectives._
import org.rknown.backend.core.http.util.ConcurrentRequestsCounter
import org.rknown.backend.core.http.{Server, ServerConf}
import org.rknown.backend.core.models.{AccessToken, Locale, User, UserSession}
import org.rknown.backend.core.node.Node.Message
import org.rknown.backend.core.node.TypedMember.UserNode
import org.rknown.backend.core.node.{MemberType, Node, TypedMember}
import org.rknown.backend.core.pekko.ExecutionContexts
import org.rknown.backend.core.pekko.actor.{ActorBuilder, AsyncActorBuilder, CustomCoordinatedShutdown, MemoryDebugging}
import org.rknown.backend.core.proto.Grpc.Command
import org.rknown.backend.core.proto.{Grpc, TraceableClient}
import org.rknown.backend.core.protobuf.services.{DataServiceClient, DataServicePowerApiHandler, MlServiceClient, SlaServiceClient, SlaServicePowerApiHandler}
import org.rknown.backend.core.util.BasicExtractors.AnyToInt
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import org.rknown.backend.core.{Conf, Constraints, protobuf}
import org.rknown.backend.files.FileStorage
import org.rknown.backend.sql.SQLDatabase
import org.rknown.backend.sql.postgresql.{PgDatabase, PgSettings}
import org.rknown.backend.user

import java.net.InetAddress
import scala.concurrent.duration.{Duration, DurationInt, MINUTES}
import scala.concurrent.{Await, ExecutionContext, Future, Promise}
import scala.io.StdIn
import scala.language.postfixOps

/**
 * Created by Vaclav Zeman on 1. 9. 2017.
 */
object Main extends ServerConf {

  val configServerPrefix: String = "cm.http.server"

  //private val logger = Logger[Main.type]

  private def getLocaleFromRequestContext(rc: RequestContext): Locale = {
    rc.request.header[`Accept-Language`].flatMap(_.languages.headOption).map(_.primaryTag().take(2)).map(Locale[Locale.Localization](_)).getOrElse(Locale.default[Locale.Localization])
  }

  private def route(implicit actors: Actors, services: Services, system: ActorSystem[_], ec: ExecutionContext): Route = {
    val nlpService = new MLService
    val anonymousService = new AnonymousService
    val secretService = new SecretService
    val userService = new UserService
    val graphService = new GraphService(new DataService, new FilesService(services.doc2pdf.requestTimeout), new GraphChatService)
    val resourceService = new ResourceService
    val pathsService = new PathsService
    val workspaceService = new WorkspaceService(new TeamService, new FolderService, pathsService)
    val authRoute = anonymousService.route ~
      userService.route ~
      graphService.route ~
      resourceService.route ~
      pathsService.route ~
      pathsService.mergeResources(None) ~
      workspaceService.route ~
      nlpService.route ~
      secretService.route
    //    val anonRoute = anonymousGraphService.userRoute ~
    //      anonymousGraphService.internalGraphsRoute ~
    //      anonymousGraphService.dbpediaGraphsRoute ~
    //      anonymousGraphService.fulltextRoute ~
    //      resourceService.route ~
    //      pathsService.route ~
    //      nlpService.route ~
    //      scraperService.route ~
    //      secretService.route
    extract(rc => getLocaleFromRequestContext(rc) /*, rc.request.attribute(AttributeKeys.remoteAddress).flatMap(_.toOption).getOrElse(InetAddress.getLocalHost), rc.request.uri, rc.request.method*/) { locale =>
      //logger.debug(s"[${ip.getHostAddress}] ${method.value}: ${uri.toString()}")
      extractClientIP { clientIp =>
        val resolvedClientIp = clientIp.toOption.getOrElse(InetAddress.getLocalHost)
        optionalHeaderValueByName("Token-Lifetime") { strLifetime =>
          val lifetime = strLifetime.collect {
            case AnyToInt(value) if value > 0 && value <= Constraints.maxLoginLifetime.toMinutes.toInt => Duration(value, MINUTES)
          }
          //          mapRejections { rejections =>
          //            rejections.foreach(println)
          //            /*println("*****")
          //            //if anonRoute returns a rejection, it is prefered over authentication failed rejection
          //            val resolvedRejections = rejections.foldLeft[Seq[Rejection]](Vector.empty[Rejection]) { (res, rejection) =>
          //              rejection match {
          //                case x: TransformationRejection => x.transform(res)
          //                case _ => res :+ rejection
          //              }
          //            }
          //            resolvedRejections.foreach(println)
          //            if (resolvedRejections.length > 1 && resolvedRejections.head.isInstanceOf[AuthenticationFailedRejection]) {
          //              resolvedRejections.tail
          //            } else {
          //              resolvedRejections
          //            }*/
          //            rejections
          //          } {
          authenticateWithTokenOrCookie(locale, lifetime).withAnonymousUser(UserSession(resolvedClientIp)) { userSession =>
            val (user, token) = userSession match {
              case UserSession.Logged(user, token) => user -> Some(token)
              case UserSession.Anon(user, _) => user -> None
            }
            withAttributes(user, userSession, locale).apply {
              conditionalDirective(token.isDefined)(withAttributes(token.get)) {
                authRoute
              }
            }
          }
          //          ~ withAttributes(locale, User.ip(resolvedClientIp).copy(locale = Some(locale)), UserSession(resolvedClientIp)).route {
          //            anonRoute
          //          }
        }
      }
    }
  }

  private def startServer(implicit actors: Actors, services: Services, ec: ExecutionContext, ecs: ExecutionContexts, system: ActorSystem[_], asyncActorBuilder: AsyncActorBuilder): Unit = {
    import org.rknown.backend.core.pekko.ToUntyped._
    implicit val crc: ConcurrentRequestsCounter = ConcurrentRequestsCounter.create()
    val server = Server(actors.root, route, this)
    S3Service.start(system.settings.config).onComplete {
      case scala.util.Success(_) => server.bind()
      case scala.util.Failure(error) =>
        Logger[Main.type].error("S3 emulator startup failed", error)
        actors.root ! Server.Command.Stop
    }
  }

  private def startServices(supervisor: ActorRef[Grpc.Command])(implicit ecs: ExecutionContexts, system: ActorSystem[_], actorBuilder: ActorBuilder, asyncActorBuilder: AsyncActorBuilder, db: PgDatabase): Future[(Sla, DataServiceClient, MlServiceClient)] = {
    implicit val ec: ExecutionContext = ecs(HttpBackground)
    implicit val ml: MlServiceClient = TraceableClient(protobuf.services.MlServiceClient(Grpc.conf("ml")))
    val slaService = backend.sla.Main.createService()
    val dataService = backend.data.Main.createService()
    Grpc(supervisor, SlaServicePowerApiHandler(slaService), Grpc.GrpcSettings.fromSettings("sla")).bind()
      .flatMap(_ => dataService)
      .flatMap { case (dataService, _, _) =>
        Grpc(supervisor, DataServicePowerApiHandler(dataService), Grpc.GrpcSettings.fromSettings("data")).bind().map(_ => dataService)
      }.map { dataService =>
        (new Sla(TraceableClient[SlaServiceClient](new SlaServiceLocal(slaService))), TraceableClient[DataServiceClient](new DataServiceLocal(dataService)), ml)
      }
  }

  def nodeBehavior(onStart: (Route, Services) => Unit): Behavior[Message] = {
    ProtectedOperations.validateConfiguration()
    Email.validateConfiguration()
    Behaviors.setup[Message] { implicit context =>
      implicit val node: ActorRef[Message] = context.self
      implicit val system: ActorSystem[_] = context.system
      implicit val ecs: ExecutionContexts = new ExecutionContexts(system.dispatchers)
      implicit val ec: ExecutionContext = ecs(HttpBackground)
      implicit val db: PgDatabase = Await.result(SQLDatabase.create(PgSettings), 1.minute)
      val userNode: UserNode = TypedMember(MemberType.User, context.spawn(user.Main.proxy(Some(db)), "user-node"))
      implicit val confirmAccessToken: Confirm.Hub[Option[AccessToken]] = context.spawn(Confirm[Option[AccessToken]](), "confirm-access-token")
      implicit val confirmUser: Confirm.Hub[User] = context.spawn(Confirm[User](), "confirm-user")
      val spawner = context.spawn(AsyncActorBuilder.spawner, "spawner")
      implicit val asyncActorBuilder: AsyncActorBuilder = AsyncActorBuilder(spawner)
      val grpcServicesSupervisor = context.spawn(Behaviors.receiveMessage[Grpc.Command] {
        case Command.Stop => Behaviors.stopped
        case Command.Started(_) => Behaviors.same
      }, "grpc-services")
      val (sla, data, mlApi) = Await.result(startServices(grpcServicesSupervisor), 30.seconds)
      val cache = TraceableClient(new MetaStorage.Sql().asInstanceOf[MetaStorage])
      val files = TraceableClient(new Files.S3(FileStorage()).asInstanceOf[Files])
      val ml = new ML(mlApi, files)
      val doc2pdf = Doc2pdfSettings.load(system.settings.config) match {
        case Doc2pdfSettings.Lambda => new Doc2pdfService(backend.files.bucketName)
        case settings: Doc2pdfSettings.Docker =>
          val background = ecs(ExecutionContexts.Background)
          val connectEngine = () => DockerContainerClient.Java.connect(settings)(background)
          val storage = Doc2pdfStorageSettings.load(settings, backend.files.bucketName)
          val runtime = new DockerConversionRuntime(storage, settings)(system, background)
          val ready = Promise[Done]()
          val pool = context.spawn(Doc2pdfPool(settings, connectEngine, runtime, ready)(background), "doc2pdf-pool")
          // An unexpected pool stop terminates this owner rather than silently resetting its capacity.
          context.watchWith(pool, Node.Message.Stop)
          CoordinatedShutdown(system).addTask(CoordinatedShutdown.PhaseBeforeServiceUnbind, "doc2pdf docker shutdown") { () =>
            Doc2pdfPool.stop(pool)
          }
          val strategy = new ConversionStrategy.Docker(
            (request, prepare) => Doc2pdfPool.submit(pool, request, prepare, settings.timeouts.engineRequest)(system, background),
            ready.future, settings.timeouts.request)
          new Doc2pdfService(strategy)
      }
      implicit val services: Services = new Services(userNode, data, cache, files, ml, sla, doc2pdf, GraphsRevisions(cache))
      implicit val userSessions: UserSessions.Hub = context.spawn(UserSessions(), "user-sessions")
      implicit val mainAdapter: ActorRef[Server.Command] = context.spawnAnonymous(Behaviors.receiveMessage[Server.Command] {
        case Server.Command.Stop =>
          node ! Node.Message.Stop
          Behaviors.stopped
        case Server.Command.Started(route) =>
          //only for testing!!!
          onStart(route, services)
          Behaviors.same
      })
      implicit val actors: Actors = new Actors
      context.watch(grpcServicesSupervisor)
      context.watch(spawner)
      context.watch(userNode.actor)
      context.watch(userSessions)
      context.watch(confirmAccessToken)
      context.watch(confirmUser)
      MemoryDebugging.start()
      // Keep all file mutations unavailable until previous-owner containers have been reconciled.
      doc2pdf.ready.onComplete {
        case scala.util.Success(_) =>
          if (CoordinatedShutdown(system).shutdownReason().isEmpty) startServer
        case scala.util.Failure(_) =>
          Logger[Main.type].error("Doc2pdf initialization failed; check Docker and S3 configuration.")
          node ! Node.Message.Stop
      }(ecs(ExecutionContexts.Background))
      val coordinatedShutdown = CoordinatedShutdown(system)
      coordinatedShutdown.addTask(CustomCoordinatedShutdown.PhasePostBeforeServiceUnbind, "persist user sessions") { () =>
        UserSessions.shutdown(system, ec, Timeout(55.seconds))
      }
      coordinatedShutdown.addTask(CustomCoordinatedShutdown.PhasePostBeforeServiceUnbind, "persist in-memory data") { () =>
        Future {
          println("Persist in-memory data started...")
          LocalRevisioning.persistAll().map { _ =>
            println("Revisions saved.")
            println("GRACEFULLY STOPPED")
            Done
          }
        }.flatten.logFailed()
      }
      Node(() => ())
    }
  }

  def main(args: Array[String]): Unit = {
    //implicit val ec: ExecutionContext = ExecutionContext.fromExecutor((runnable: Runnable) => new Thread(runnable).start())
    val system = ActorSystem(nodeBehavior((_, _) => {}), "TwillLocal")
    if (Conf[Boolean](s"$configServerPrefix.stop-on-press").value) {
      println("Press enter to stop the server.")
      StdIn.readLine()
      system ! Message.Stop
    }
  }

}
