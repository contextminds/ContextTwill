package org.rknown.backend.api.utils

import org.apache.pekko.NotUsed
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.http.scaladsl.model.headers.{ByteRange, EntityTagRange}
import org.apache.pekko.http.scaladsl.model.{ContentRange, ContentType, HttpEntity, HttpHeader, HttpMethods, MediaTypes, RequestEntity, StatusCodes, headers => headersP}
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.Route
import org.apache.pekko.stream.SourceShape
import org.apache.pekko.stream.scaladsl.{Broadcast, GraphDSL, Sink, Source}
import org.apache.pekko.util.ByteString
import org.rknown.backend.api.utils.CustomDirectives.ifMatchEtagHeader
import org.rknown.backend.core.http.marshaller.BooleanToResponseMarshaller.noDataToResponseMarshaller
import org.rknown.backend.core.http.util.BasicRejections.NotFoundRejection
import org.rknown.backend.core.models._
import org.rknown.backend.core.util.BasicExceptions.ServiceException
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.files.models.FileInfo
import org.rknown.backend.files.storage.Downloader.DownloadPart
import org.rknown.backend.files.storage.Storage
import org.rknown.backend.files.storage.Uploader.UploadPart
import spray.json.JsValue

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future, Promise}

trait Files {
  def putJson(path: String, data: JsValue, etag: Option[String]): Future[FileInfo]

  def upload(path: String, contentType: ContentType, contentSize: Long, etag: Option[String], data: Source[ByteString, _]): Future[FileInfo]

  def getFiles(folder: String): Future[Seq[FileInfo]]

  def download(path: String, range: Option[ByteRange.Slice]): Future[(FileInfo, Source[ByteString, _])]

  def downloadOpt(path: String, range: Option[ByteRange.Slice]): Future[Option[(FileInfo, Source[ByteString, _])]]

  def fileInfo(path: String): Future[Option[FileInfo]]

  def deleteFile(path: String): Future[Option[FileInfo]]

  def deleteFolder(path: String): Future[Seq[FileInfo]]

  def deleteFolderDirectly(path: String): Future[NoData]

  def copy(source: String, target: String): Future[NoData]
}

object Files {

  object Paths {
    def folderPath(user: User)(implicit ec: ExecutionContext): Future[String] = user.id.extractFuture[Id.Name].map(userId => s"users/${userId.name}")

    def folderPath(workspace: Workspace)(implicit ec: ExecutionContext): Future[String] = workspace.id.extractFuture[Id.Name].map(workspaceId => s"workspaces/${workspaceId.name}")

    def graphFilesFolderPath(graph: Graph)(implicit ec: ExecutionContext): Future[String] = graph.id.extractFuture[Id.Name].map(graphId => s"maps/${graphId.name}")

    def graphChatsFolderPath(graphId: Id.Name): Future[String] = Future.successful(s"mapChats/${graphId.name}")

    def graphChatsFolderPath(graph: Graph)(implicit ec: ExecutionContext): Future[String] = graph.id.extractFuture[Id.Name].flatMap(graphChatsFolderPath)

    def graphChatSessionFolderPath(graphChatSession: GraphChatSession)(implicit ec: ExecutionContext): Future[String] = graphChatsFolderPath(graphChatSession.graph).map(x => s"$x/${graphChatSession.id.id.toString}")
  }

  class S3(storage: Storage)(implicit ec: ExecutionContext, system: ActorSystem[_]) extends Files {
    def putJson(path: String, data: JsValue, etag: Option[String]): Future[FileInfo] = {
      val bytes = ByteString(data.compactPrint, "UTF-8")
      upload(path, MediaTypes.`application/json`, bytes.length, etag, Source.single(bytes))
    }

    def upload(path: String, contentType: ContentType, contentSize: Long, etag: Option[String], data: Source[ByteString, _]): Future[FileInfo] = {
      val headerSource = Source.single(UploadPart.Header(path, contentType, contentSize, etag))
      val dataSource = data.map(bytes => UploadPart.Data(bytes)).mapMaterializedValue(_ => NotUsed.notUsed())
      val uploaded = Promise[NoData]()
      val source = Source.fromGraph(GraphDSL.createGraph(headerSource.concat(dataSource).mapMaterializedValue(_ => NoData)) { implicit builder =>
        in =>
          import GraphDSL.Implicits._
          val bcast = builder.add(Broadcast[UploadPart](2))
          in ~> bcast.in
          bcast.out(0) ~> Sink.onComplete(_ => uploaded.success(NoData))
          SourceShape.of(bcast.out(1))
      })
      val uploadingRes = storage.upload(source)
      uploaded.future.transformWith(_ => uploadingRes)
    }

    def getFiles(folder: String): Future[Seq[FileInfo]] = storage.listFiles(folder)

    def download(path: String, range: Option[ByteRange.Slice]): Future[(FileInfo, Source[ByteString, _])] = {
      storage.downloading(path, range.map(x => x.first to x.last)).prefixAndTail(1).runWith(Sink.head).flatMap {
        case (Seq(header: DownloadPart.Header), data) =>
          val fileInfo = FileInfo(path, header.size, Instant.ofEpochMilli(header.lastModified.clicks), if (header.contentType.isEmpty) None else Some(header.contentType), header.etag)
          val dataStream = data.collect {
            case DownloadPart.Data(bytes) => bytes
          }
          Future.successful(fileInfo -> dataStream)
        case (_, data) =>
          data.runWith(Sink.cancelled)
          Future.failed(NotFoundRejection)
      }
    }

    def downloadOpt(path: String, range: Option[ByteRange.Slice]): Future[Option[(FileInfo, Source[ByteString, _])]] = {
      download(path, range).map(Option(_)).recover {
        case NotFoundRejection => None
        case th: ServiceException if th.statusCode == 404 => None
      }
    }

    def fileInfo(path: String): Future[Option[FileInfo]] = storage.fileInfo(path)

    def deleteFile(path: String): Future[Option[FileInfo]] = fileInfo(path).flatMap {
      case Some(fileInfo) => storage.delete(path).map(_ => Some(fileInfo))
      case None => Future.successful(None)
    }

    def deleteFolder(path: String): Future[Seq[FileInfo]] = getFiles(path).flatMap(fileInfos => storage.deleteFolder(path).map(_ => fileInfos))

    def deleteFolderDirectly(path: String): Future[NoData] = storage.deleteFolder(path)

    def copy(source: String, target: String): Future[NoData] = storage.copy(source, target)
  }

  def uploadRoute(uploader: (RequestEntity, Option[String]) => Future[FileInfo]): Route = extractRequestEntity { entity =>
    validate(entity.contentLengthOption.isDefined, "Content length must be specified") {
      ifMatchEtagHeader { etag =>
        onSuccess(uploader(entity, etag)) { fileInfo =>
          respondWithHeaders(headersP.ETag(fileInfo.etag)) {
            complete(NoData)
          }
        }
      }
    }
  }

  def downloadRoute(downloader: Option[ByteRange.Slice] => Future[(FileInfo, Source[ByteString, _])], metadataFetcher: Option[() => Future[Option[FileInfo]]], withRanges: Boolean, headers: IterableOnce[HttpHeader] = Nil)(implicit ec: ExecutionContext, system: ActorSystem[_]): Route = (get | head) {
    optionalHeaderValueByType(headersP.Range) { range =>
      val parsedRange = if (withRanges) range.filter(_.rangeUnit == headersP.RangeUnits.Bytes).flatMap(_.ranges.headOption).collect {
        case x: headersP.ByteRange.Slice => x
      } else None
      validate(range.isEmpty || parsedRange.isDefined, "Invalid byte range, ranges are not supported or only a single slice is supported.") {
        extractMethod { method =>
          val fetchedData = if (method == HttpMethods.HEAD && metadataFetcher.isDefined) {
            metadataFetcher.get().flatMap {
              case Some(fileInfo) => Future.successful(fileInfo -> Source.empty[ByteString])
              case None => Future.failed(NotFoundRejection)
            }
          } else {
            downloader(parsedRange)
          }
          onSuccess(fetchedData) { (fileInfo, data) =>
            respondWithHeaders((parsedRange.iterator.map(x => headersP.`Content-Range`(ContentRange(x.first, x.last))) ++ Iterator(
              headersP.`Last-Modified`(fileInfo.lastModifiedModel),
              headersP.ETag(fileInfo.etag)
            ) ++ (if (withRanges) Some(headersP.`Accept-Ranges`(headersP.RangeUnits.Bytes)) else None) ++ headers).toList) {
              optionalHeaderValueByType(headersP.`If-Modified-Since`) {
                case Some(ifModifiedSince) if fileInfo.lastModifiedModel <= ifModifiedSince.date =>
                  data.runWith(Sink.cancelled)
                  complete(StatusCodes.NotModified)
                case _ =>
                  optionalHeaderValueByType(headersP.`If-Match`) { ifMatch =>
                    val matched = ifMatch.forall(_.m match {
                      case EntityTagRange.* => true
                      case EntityTagRange.Default(tags) => tags.exists(_.tag == fileInfo.etag)
                    })
                    if (!matched) {
                      data.runWith(Sink.cancelled)
                      complete(StatusCodes.PreconditionFailed)
                    } else {
                      if (method == HttpMethods.HEAD) {
                        data.runWith(Sink.cancelled)
                        complete(HttpEntity.Default(fileInfo.contentTypeModel.getOrElse(MediaTypes.`application/octet-stream`), fileInfo.size, Source.empty))
                      } else {
                        complete(HttpEntity(fileInfo.contentTypeModel.getOrElse(MediaTypes.`application/octet-stream`), fileInfo.size, data))
                      }
                    }
                  }
              }
            }
          }
        }
      }
    }
  }

}
