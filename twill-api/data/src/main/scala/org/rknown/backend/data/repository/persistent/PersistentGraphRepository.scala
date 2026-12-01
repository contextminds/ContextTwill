package org.rknown.backend.data.repository.persistent

import org.apache.commons.io.FileUtils
import org.apache.jena.rdf.model.Model
import org.apache.jena.riot.{RDFDataMgr, RDFFormat}
import org.rknown.backend.core.Conf
import org.rknown.backend.core.http.formats.RdfMediaTypes
import org.rknown.backend.core.http.util.ImmutableModel
import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models.{Email, Id}
import org.rknown.backend.core.rdf.Triple.RdfTriple
import org.rknown.backend.core.rdf.{Ontology, Prefix, Triple, TripleItem}
import org.rknown.backend.core.util.SafeFileOps.{getFileOrCreate, synchronizedIO}
import org.rknown.backend.data.confPrefix
import org.rknown.backend.data.repository.GraphItem
import org.rknown.backend.data.repository.ImmutableModelOps._

import java.io.{BufferedInputStream, BufferedOutputStream, File, OutputStream}
import java.time.Instant
import scala.jdk.CollectionConverters._
import scala.util.hashing.byteswap64

/**
  * Created by Vaclav Zeman on 26. 9. 2018.
  */
object PersistentGraphRepository {

  private val rootDirPath = Conf[String](confPrefix + ".repository.dir").value

  private def hashId(id: Long): (Int, Int) = (id % 1000).toInt -> (math.abs(byteswap64(id)) % 1000).toInt

  private def hashId(id: Id.Name): (Int, Int) = hashId(id.toNumber.map(_.number).getOrElse(0L))

  //private def getUserDir(user: Id.Name): File = getDirOrCreate(rootDirPath + "/users/" + hashId(user) + "/" + user.name)

  //private def getUserEmailDir(email: String): File = getDirOrCreate(rootDirPath + "/emails/" + hashId(email.hashCode) + "/" + Base64.getEncoder.encodeToString(email.getBytes("UTF-8")))

  //private def getWorkspaceDgetUserDirir(workspace: Id.Name): File = getDirOrCreate(rootDirPath + "/workspaces/" + workspace.name)

  private def getWorkspaceDir(workspace: Id.Name) = new File(rootDirPath + "/workspaces/" + workspace.name)

  private def getWorkspaceGraphsDir(workspace: Id.Name) = new File(getWorkspaceDir(workspace), "graphs")

  private def getFolderDir(workspace: Id.Name, folder: Id.Name) = new File(getWorkspaceDir(workspace), "folders/" + folder.name)

  private def getWorkspaceGraphFile(workspace: Id.Name, graph: Id.Name) = {
    val (hash1, hash2) = hashId(graph)
    val dir = new File(getWorkspaceGraphsDir(workspace), s"$hash1/$hash2")
    new File(dir, s"${graph.name}.link")
  }

  private def getFolderGraphFile(workspace: Id.Name, folder: Id.Name, graph: Id.Name) = {
    val dir = getFolderDir(workspace, folder)
    new File(dir, s"${graph.name}.link")
  }

  private def getGraphFile(graph: Id.Name, meta: Boolean): File = {
    val (hash1, hash2) = hashId(graph)
    val dir = new File(rootDirPath + "/graphs/" + hash1 + "/" + hash2)
    new File(dir, s"${graph.name}.${if (meta) "meta" else "ttl"}")
  }

  private def readData(file: File) = synchronizedIO(file) { lockedFile =>
    lockedFile.read { is =>
      val bis = new BufferedInputStream(is)
      try {
        val data = Iterator.continually(bis.read()).takeWhile(_ != -1).map(_.toByte).toArray
        ImmutableModel(RdfMediaTypes.`text/turtle`, data)
      } finally {
        bis.close()
      }
    }
  }

  def getAll: Iterator[GraphItem] = {
    val dir = new File(rootDirPath + "/graphs")
    for {
      graphsDir <- Iterator(dir).filter(_.isDirectory).flatMap(_.listFiles().iterator).filter(_.isDirectory).flatMap(_.listFiles().iterator.filter(_.isDirectory))
      graphFile <- graphsDir.listFiles().iterator.filter(file => file.isFile && file.getName.endsWith(".meta"))
      graphItem <- getGraph(Id.Name(graphFile.getName.stripSuffix(".meta")))
    } yield {
      graphItem
    }
  }

  def getGraph(graph: Long): Option[GraphItem] = getGraph(Id.Number(graph).toName)

  def getGraph(graph: Id.Name): Option[GraphItem] = {
    Some(getGraphFile(graph, meta = true)).filter(_.isFile).map(file => readData(file).triples).filter(_.nonEmpty).map { triples =>
      var isPrivate = false
      var owner = Option.empty[Id.Name]
      var viewers = Set.empty[Email]
      var workspace = Option.empty[Id.Name]
      var folders = Set.empty[Id.Name]
      var name = Option.empty[String]
      var createdAt = Instant.EPOCH
      var lastModified = Instant.EPOCH
      triples.foreach {
        case Triple(_, p, TripleItem.BooleanValue(x)) if p.isSameAs(Ontology.`cm:private`) => isPrivate = x
        case Triple(_, p, x: TripleItem.Number) =>
          if (p.isSameAs(Ontology.`dc:created`)) {
            createdAt = Instant.ofEpochMilli(x.toLong)
          } else if (p.isSameAs(Ontology.`dc:modified`)) {
            lastModified = Instant.ofEpochMilli(x.toLong)
          }
        case Triple(_, p, uri: TripleItem.Uri) =>
          if (p.isSameAs(Ontology.`dc:creator`)) {
            owner = Some(Id.Uri(uri.toLongUri.label).toName)
          } else if (p.isSameAs(Ontology.`cm:isMemberOf`)) {
            workspace = Some(Id.Uri(uri.toLongUri.label).toName)
          } else if (p.isSameAs(Ontology.`cm:folder`)) {
            folders = folders + Id.Uri(uri.toLongUri.label).toName
          }
        case Triple(_, p, TripleItem.Text(x, _)) =>
          if (p.isSameAs(Ontology.`cm:viewer`)) {
            viewers = viewers + Email(x)
          } else if (p.isSameAs(Ontology.`rdfs:label`)) {
            name = Some(x)
          }
        case _ =>
      }
      (owner, name) match {
        case (Some(owner), name) => GraphItem(graph)(isPrivate, owner, viewers, workspace, folders, name.getOrElse(""), createdAt, lastModified)
        case _ => throw new NoSuchElementException("Owner field is missing.")
      }
    }
  }

  def getWorkspaceGraphs(workspace: Id.Name): Iterator[Id.Name] = Iterator(getWorkspaceGraphsDir(workspace))
    .filter(_.isDirectory)
    .flatMap(_.listFiles().iterator)
    .filter(_.isDirectory)
    .flatMap(_.listFiles().iterator.filter(_.isDirectory))
    .flatMap(_.listFiles().iterator.filter(_.isFile))
    .map(x => Id.Name(x.getName.stripSuffix(".link")))

  def getWorkspaceFolders(workspace: Id.Name): Iterator[Id.Name] = Iterator(new File(getWorkspaceDir(workspace), "folders"))
    .filter(_.isDirectory)
    .flatMap(_.listFiles().iterator)
    .filter(_.isDirectory)
    .map(x => Id.Name(x.getName))

  def getFolderGraphs(workspace: Id.Name, folder: Id.Name): Iterator[Id.Name] = Iterator(getFolderDir(workspace, folder))
    .filter(_.isDirectory)
    .flatMap(_.listFiles().iterator)
    .filter(_.isFile)
    .map(x => Id.Name(x.getName.stripSuffix(".link")))

  private def deleteFileWithEmptyParents(file: File): Unit = {
    file.delete() && file.getParentFile.delete() && file.getParentFile.getParentFile.delete()
  }

  private def saveGraphMeta(graph: GraphItem): Unit = {
    val file = getGraphFile(graph.id, true)
    if (!file.getParentFile.exists()) {
      file.getParentFile.mkdirs()
    }
    val uri = TripleItem.LongUri(graph.id.toUri(Prefix.cmg).uri)
    val viewers = graph.viewers.iterator.map(x => Triple(uri, Ontology.`cm:viewer`, TripleItem.Text(x.email)))
    val folders = graph.folders.iterator.map(x => Triple(uri, Ontology.`cm:folder`, TripleItem.LongUri(x.toUri(Prefix.cms).uri)))
    val workspace = graph.workspace.iterator.map(x => Triple(uri, Ontology.`cm:isMemberOf`, TripleItem.LongUri(x.toUri(Prefix.cmr).uri)))
    val triples = Iterator(
      Triple(uri, Ontology.`rdfs:label`, TripleItem.Text(graph.name)),
      Triple(uri, Ontology.`dc:creator`, TripleItem.LongUri(graph.owner.toUri(Prefix.cmu).uri)),
      Triple(uri, Ontology.`dc:created`, TripleItem.Number(graph.createdAt.toEpochMilli)),
      Triple(uri, Ontology.`dc:modified`, TripleItem.Number(graph.lastModified.toEpochMilli)),
      Triple(uri, Ontology.`cm:private`, TripleItem.BooleanValue(graph.isPrivate))
    ) ++ viewers ++ folders ++ workspace
    synchronizedIO(file) { lockedFile =>
      lockedFile.write { os =>
        val bos = new BufferedOutputStream(os)
        try {
          RDFDataMgr.writeTriples(bos, triples.map(Triple.tripleToJenaTriple).asJava)
        } finally {
          bos.close()
        }
      }
    }
  }

  def saveGraph(graph: GraphItem, oldGraph: Option[GraphItem] = None): Unit = {
    saveGraphMeta(graph)
    for {
      oldGraph <- oldGraph
      workspace <- oldGraph.workspace
    } {
      for (folder <- oldGraph.folders.diff(graph.folders)) {
        getFolderGraphFile(workspace, folder, graph.id).delete()
      }
      if (graph.workspace.isEmpty) {
        deleteFileWithEmptyParents(getWorkspaceGraphFile(workspace, graph.id))
      }
    }
    for (workspace <- graph.workspace) {
      val workspaceGraphFile = getWorkspaceGraphFile(workspace, graph.id)
      getFileOrCreate(workspaceGraphFile)
      for (folder <- graph.folders) {
        val folderGraphFile = getFolderGraphFile(workspace, folder, graph.id)
        getFileOrCreate(folderGraphFile)
      }
    }
  }

  def getModel(graph: Long): Option[ImmutableModel] = getModel(Id.Number(graph).toName)

  def getModel(graphItem: GraphItem): Option[ImmutableModel] = getModel(graphItem.id)

  def getModel(graph: Id.Name): Option[ImmutableModel] = {
    Some(getGraphFile(graph, false)).filter(_.isFile).map { file =>
      readData(file)
    }
  }

  private def saveModel(graph: Id.Name, writer: OutputStream => Unit): Unit = {
    val file = getFileOrCreate(getGraphFile(graph, false))
    synchronizedIO(file) { lockedFile =>
      lockedFile.write { os =>
        val bos = new BufferedOutputStream(os)
        try {
          writer(bos)
        } finally {
          bos.close()
        }
      }
    }
  }

  private def saveModel(graphItem: GraphItem, writer: OutputStream => Unit): GraphItem = {
    saveModel(graphItem.id, writer)
    val updatedGraphItem = graphItem.withLastModified(Instant.now())
    saveGraphMeta(updatedGraphItem)
    updatedGraphItem
  }

  def saveModel(graphItem: GraphItem, model: Model): GraphItem = saveModel(graphItem, (os: OutputStream) => RDFDataMgr.write(os, model, RDFFormat.TURTLE))

  def saveModel(graphItem: GraphItem, triples: Iterable[RdfTriple]): GraphItem = saveModel(graphItem, (os: OutputStream) => triples.save(RDFFormat.TURTLE_BLOCKS, os))

  def saveModel(graph: Id.Name, triples: Iterable[RdfTriple]): Unit = saveModel(graph, (os: OutputStream) => triples.save(RDFFormat.TURTLE_BLOCKS, os))

  def saveModel(graph: Id.Name, model: Model): Unit = saveModel(graph, (os: OutputStream) => RDFDataMgr.write(os, model, RDFFormat.TURTLE))

  def saveModel(graph: Id.Name, bytes: Array[Byte]): Unit = saveModel(graph, (os: OutputStream) => os.write(bytes))

  def deleteGraph(graphItem: GraphItem): Unit = {
    for (workspace <- graphItem.workspace) {
      for (folder <- graphItem.folders) {
        getFolderGraphFile(workspace, folder, graphItem.id).delete()
      }
      deleteFileWithEmptyParents(getWorkspaceGraphFile(workspace, graphItem.id))
    }
    Some(getGraphFile(graphItem.id, false)).filter(_.isFile).foreach { file =>
      synchronizedIO(file)(_.delete())
    }
    Some(getGraphFile(graphItem.id, true)).filter(_.isFile).foreach { file =>
      synchronizedIO(file)(_.delete())
      file.getParentFile.delete() && file.getParentFile.getParentFile.delete()
    }
  }

  def deleteFolder(workspace: Id.Name, folder: Id.Name): Unit = FileUtils.deleteDirectory(getFolderDir(workspace, folder))

  def deleteWorkspace(workspace: Id.Name): Unit = FileUtils.deleteDirectory(getWorkspaceDir(workspace))

}
