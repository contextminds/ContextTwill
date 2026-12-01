package org.rknown.backend.api.utils

import org.rknown.backend.core.email.EmailTemplate
import org.rknown.backend.core.models.{Locale, Workspace}

object EmailTemplates {

  object ActivationCode {
    def apply(code: String, locale: Locale): EmailTemplate.Email = {
      EmailTemplate.render(
        "ActivationCode",
        locale.code,
        Map(
          "code" -> code
        )
      )
    }
  }

  object NewSubuser {
    def apply(from: String): EmailTemplate.Email = {
      EmailTemplate.render(
        "NewSubuser",
        Locale.default(Locale.Localization).code,
        Map(
          "from" -> from
        )
      )
    }
  }

  object NewWorkspaceMember {
    def apply(workspace: Workspace, from: String, email: String): EmailTemplate.Email = {
      EmailTemplate.render(
        "NewWorkspaceMember",
        "en",
        Map(
          "workspace" -> workspace.name,
          "from" -> from,
          "email" -> email
        )
      )
    }
  }

  object NewWorkspaceNoExistingMember {
    def apply(workspace: Workspace, from: String, code: String, email: String): EmailTemplate.Email = {
      EmailTemplate.render(
        "NewWorkspaceNoExistingMember",
        "en",
        Map(
          "workspace" -> workspace.name,
          "from" -> from,
          "code" -> code,
          "email" -> email
        )
      )
    }
  }

  object NewWorkspaceAdmin {
    def apply(workspace: Workspace, from: String, email: String): EmailTemplate.Email = {
      EmailTemplate.render(
        "NewWorkspaceAdmin",
        "en",
        Map(
          "workspace" -> workspace.name,
          "from" -> from,
          "email" -> email
        )
      )
    }
  }

  object NewWorkspaceNoExistingAdmin {
    def apply(workspace: Workspace, from: String, code: String, email: String): EmailTemplate.Email = {
      EmailTemplate.render(
        "NewWorkspaceNoExistingAdmin",
        "en",
        Map(
          "workspace" -> workspace.name,
          "from" -> from,
          "code" -> code,
          "email" -> email
        )
      )
    }
  }

  object NewGraphNoExistingViewer {
    def apply(graphName: String, code: String, email: String): EmailTemplate.Email = {
      EmailTemplate.render(
        "NewGraphNoExistingViewer",
        "en",
        Map(
          "graph" -> graphName,
          "code" -> code,
          "email" -> email
        )
      )
    }
  }

  object ResetPassword {
    def apply(code: String, locale: Locale): EmailTemplate.Email = {
      EmailTemplate.render(
        "ResetPassword",
        locale.code,
        Map(
          "code" -> code
        )
      )
    }
  }

}
