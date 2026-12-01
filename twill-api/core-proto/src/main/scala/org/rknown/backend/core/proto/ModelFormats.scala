package org.rknown.backend.core.proto

import org.rknown.backend.core.models.Locale
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.ProtoConversions.{Empty, PimpedModelForProto, ProtoFormat}
import org.rknown.backend.core.{models, protobuf}
import spray.json.deserializationError

import java.net.InetAddress
import java.time.Instant
import java.util.UUID

object ModelFormats {

  implicit object EmptyId extends Empty[protobuf.models.id.Id] {
    def empty: protobuf.models.id.Id = protobuf.models.id.Id.Empty
  }

  implicit val idProtoFormat: ProtoFormat[protobuf.models.id.Id, models.Id] = new ProtoFormat[protobuf.models.id.Id, models.Id] {
    def read(proto: protobuf.models.id.Id): models.Id = proto match {
      case protobuf.models.id.Id.Empty => models.Id.Empty
      case x: protobuf.models.id.Uri => models.Id.Uri(x.value)
      case x: protobuf.models.id.Name => x.fromProto
      case x: protobuf.models.id.SharedName => x.fromProto
      case x: protobuf.models.id.Email => models.Id.Email(x.value)
      case x: protobuf.models.id.UUID => models.Id.UUID(UUID.fromString(x.value))
      case x: protobuf.models.id.Hashed => models.Id.Hashed(x.value)
      case x: protobuf.models.id.Number => models.Id.Number(x.value)
      case x: protobuf.models.id.TwoNumbers => models.Id.TwoNumbers(x.value1, x.value2)
      case x: protobuf.models.id.Composed => models.Id.Composed(x.ids.map(read))
      case x: protobuf.models.id.Ip => models.Id.Ip(InetAddress.getByName(x.value))
    }

    def write(model: models.Id): protobuf.models.id.Id = model match {
      case models.Id.Empty => protobuf.models.id.Id.Empty
      case x: models.Id.Uri => protobuf.models.id.Uri(x.uri)
      case x: models.Id.Name => x.toProto
      case x: models.Id.SharedName => x.toProto
      case x: models.Id.Email => protobuf.models.id.Email(x.email.email)
      case x: models.Id.UUID => protobuf.models.id.UUID(x.id.toString)
      case x: models.Id.Hashed => protobuf.models.id.Hashed(x.hash)
      case x: models.Id.Number => protobuf.models.id.Number(x.number)
      case x: models.Id.TwoNumbers => protobuf.models.id.TwoNumbers(x.number1, x.number2)
      case x: models.Id.Ip => protobuf.models.id.Ip(x.ip.getHostAddress)
      case x: models.Id.Composed => protobuf.models.id.Composed(x.ids.map(_.toProto(idProtoFormat)))
    }
  }

  implicit val idNameProtoFormat: ProtoFormat[protobuf.models.id.Name, models.Id.Name] = new ProtoFormat[protobuf.models.id.Name, models.Id.Name] {
    def read(proto: protobuf.models.id.Name): models.Id.Name = models.Id.Name(proto.value)

    def write(model: models.Id.Name): protobuf.models.id.Name = protobuf.models.id.Name(model.name)
  }

  implicit val idSharedNameProtoFormat: ProtoFormat[protobuf.models.id.SharedName, models.Id.SharedName] = new ProtoFormat[protobuf.models.id.SharedName, models.Id.SharedName] {
    def read(proto: protobuf.models.id.SharedName): models.Id.SharedName = models.Id.SharedName(proto.value)

    def write(model: models.Id.SharedName): protobuf.models.id.SharedName = protobuf.models.id.SharedName(model.name)
  }

  implicit val userProtoFormat: ProtoFormat[protobuf.models.User, models.User] = new ProtoFormat[protobuf.models.User, models.User] {
    def read(proto: protobuf.models.User): models.User = models.User(proto.id.fromProto[models.Id], proto.email, proto.nick, if (proto.locale.isEmpty) None else Some(models.Locale[Locale.Localization](proto.locale)))

    def write(model: models.User): protobuf.models.User = protobuf.models.User(model.id.toProto, model.email.email, model.nick, model.locale.map(_.toString).getOrElse(""))
  }

  implicit val permissionLevelProtoFormat: ProtoFormat[protobuf.models.PermissionLevel, models.PermissionLevel] = new ProtoFormat[protobuf.models.PermissionLevel, models.PermissionLevel] {
    def read(proto: protobuf.models.PermissionLevel): models.PermissionLevel = proto match {
      case protobuf.models.PermissionLevel.CanAdd => models.PermissionLevel.CanAdd
      case protobuf.models.PermissionLevel.CanRead => models.PermissionLevel.CanRead
      case protobuf.models.PermissionLevel.CanRemove => models.PermissionLevel.CanRemove
      case protobuf.models.PermissionLevel.Unrecognized(_) => models.PermissionLevel.CanRead
    }

    def write(model: models.PermissionLevel): protobuf.models.PermissionLevel = model match {
      case models.PermissionLevel.CanAdd => protobuf.models.PermissionLevel.CanAdd
      case models.PermissionLevel.CanRead => protobuf.models.PermissionLevel.CanRead
      case models.PermissionLevel.CanRemove => protobuf.models.PermissionLevel.CanRemove
    }
  }

  implicit val scopeProtoFormat: ProtoFormat[protobuf.models.Scope, models.Scope] = new ProtoFormat[protobuf.models.Scope, models.Scope] {
    private val FolderMatcher = "(.+?):(.+)".r

    def read(proto: protobuf.models.Scope): models.Scope = proto match {
      case protobuf.models.Scope(protobuf.models.ScopeType.USER, _, _) => models.Scope.User
      case protobuf.models.Scope(protobuf.models.ScopeType.FOLDER, x, _) => x match {
        case FolderMatcher(workspace, folder) => models.Scope.Folder(models.Id.Name(workspace), models.Id.Name(folder))
        case _ => deserializationError("Invalid folder scope")
      }
      case protobuf.models.Scope(protobuf.models.ScopeType.PUBLIC, _, _) => models.Scope.Public
      case protobuf.models.Scope(protobuf.models.ScopeType.WORKSPACE, x, _) => models.Scope.Workspace(models.Id.Name(x))
      case protobuf.models.Scope(protobuf.models.ScopeType.Unrecognized(_), _, _) => models.Scope.User
    }

    def write(model: models.Scope): protobuf.models.Scope = model match {
      case models.Scope.User => protobuf.models.Scope(protobuf.models.ScopeType.USER)
      case models.Scope.Folder(workspace, id) => protobuf.models.Scope(protobuf.models.ScopeType.FOLDER, s"${workspace.name}:${id.name}")
      case models.Scope.Public => protobuf.models.Scope(protobuf.models.ScopeType.PUBLIC)
      case models.Scope.Workspace(id) => protobuf.models.Scope(protobuf.models.ScopeType.WORKSPACE, id.name)
    }
  }

  implicit val permissionsProtoFormat: ProtoFormat[protobuf.models.Permissions, models.Permissions] = new ProtoFormat[protobuf.models.Permissions, models.Permissions] {
    def read(proto: protobuf.models.Permissions): models.Permissions = {
      val it = for {
        x <- proto.workspaces.iterator
        role <- models.Role(x.role).iterator
      } yield {
        models.Id.Name(x.name) -> models.Permissions.Workspace(
          role,
          x.folders.iterator.map(x => models.Id.Name(x.name) -> x.perm.fromProto[Set[models.PermissionLevel]]).toMap
        )
      }
      models.Permissions(it.toMap)
    }

    def write(model: models.Permissions): protobuf.models.Permissions = protobuf.models.Permissions(model.workspaces.iterator.map { case (name, workspace) =>
      protobuf.models.WorkspacePermissions(name.name, workspace.role.toString, workspace.folders.iterator.map { case (name, permissions) =>
        protobuf.models.FolderPermissions(name.name, permissions.toProto(setProtoWriter))
      }.toSeq)
    }.toSeq)
  }

  implicit val graphProtoFormat: ProtoFormat[protobuf.models.Graph, models.Graph] = new ProtoFormat[protobuf.models.Graph, models.Graph] {
    def read(proto: protobuf.models.Graph): models.Graph = models.Graph(
      proto.id.fromProto[models.Id],
      proto.user.fromProto[models.Id],
      proto.workspace.fromProto[Option[models.Id]],
      proto.name,
      proto.isPrivate,
      proto.linkSharing,
      proto.lastEdit.fromProto[Instant],
      proto.created.fromProto[Instant],
      proto.comment,
      proto.tags.toSet
    )

    def write(model: models.Graph): protobuf.models.Graph = protobuf.models.Graph(
      model.id.toProto,
      model.user.toProto,
      model.workspace.toProto[protobuf.models.id.Id],
      model.name,
      model.isPrivate,
      model.linkSharing,
      Option(model.lastEdit).toProto,
      Option(model.created).toProto,
      model.comment,
      model.tags.toProto
    )
  }

  implicit val workspaceProtoFormat: ProtoFormat[protobuf.models.Workspace, models.Workspace] = new ProtoFormat[protobuf.models.Workspace, models.Workspace] {
    def read(proto: protobuf.models.Workspace): models.Workspace = models.Workspace(
      proto.id.fromProto[models.Id],
      proto.name,
      proto.owner.fromProto[models.Id]
    )

    def write(model: models.Workspace): protobuf.models.Workspace = protobuf.models.Workspace(
      model.id.toProto,
      model.name,
      model.owner.toProto
    )
  }

  implicit val folderProtoFormat: ProtoFormat[protobuf.models.Folder, models.Folder] = new ProtoFormat[protobuf.models.Folder, models.Folder] {
    def read(proto: protobuf.models.Folder): models.Folder = models.Folder(
      proto.id.fromProto[models.Id],
      proto.name,
      proto.workspace.fromProto[models.Id],
      proto.parent.fromProto[Option[models.Id]]
    )

    def write(model: models.Folder): protobuf.models.Folder = protobuf.models.Folder(
      model.id.toProto,
      model.name,
      model.workspace.toProto,
      model.parent.toProto[protobuf.models.id.Id]
    )
  }

  implicit val graphViewerRoleProtoFormat: ProtoFormat[protobuf.models.GraphViewerRole, models.GraphViewer.Role] = new ProtoFormat[protobuf.models.GraphViewerRole, models.GraphViewer.Role] {
    def read(proto: protobuf.models.GraphViewerRole): models.GraphViewer.Role = proto match {
      case protobuf.models.GraphViewerRole.Editor => models.GraphViewer.Editor
      case _ => models.GraphViewer.Viewer
    }

    def write(model: models.GraphViewer.Role): protobuf.models.GraphViewerRole = model match {
      case models.GraphViewer.Viewer => protobuf.models.GraphViewerRole.Viewer
      case models.GraphViewer.Editor => protobuf.models.GraphViewerRole.Editor
    }
  }

  implicit val graphViewerProtoFormat: ProtoFormat[protobuf.models.GraphViewer, models.GraphViewer] = new ProtoFormat[protobuf.models.GraphViewer, models.GraphViewer] {
    def read(proto: protobuf.models.GraphViewer): models.GraphViewer = models.GraphViewer(
      proto.email,
      proto.role.fromProto[models.GraphViewer.Role]
    )

    def write(model: models.GraphViewer): protobuf.models.GraphViewer = protobuf.models.GraphViewer(
      model.email.email,
      model.role.toProto
    )
  }

}
