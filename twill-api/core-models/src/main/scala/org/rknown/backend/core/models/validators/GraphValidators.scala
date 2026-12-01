package org.rknown.backend.core.models.validators

import org.rknown.backend.core.models.{Folder, GraphViewer}
import org.rknown.backend.core.validators.CommonValidators._
import org.rknown.backend.core.validators.{CommonValidators, Validator}

import scala.util.Try

/**
  * Created by Vaclav Zeman on 29. 8. 2018.
  */
object GraphValidators {

  case object GraphName extends Validator[String] {
    def validate(x: String): Try[String] = {
      Validator.validate(x.trim)(NonEmpty("InvalidGraphName") & DefaultMaxLength("InvalidGraphName"))
    }
  }

  case object FolderValidator extends Validator[Folder] {
    def validate(x: Folder): Try[Folder] = Validator.validate(x)((CommonValidators.NonEmpty() & CommonValidators.DefaultMaxLength()).map(_.name))
  }

  case object GraphViewerValidator extends Validator[GraphViewer] {
    def validate(x: GraphViewer): Try[GraphViewer] = Validator.validate(x)((CommonValidators.IsEmpty() | CommonValidators.EmailValidator).map(_.email.email))
  }

}