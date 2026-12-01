package org.rknown.backend.core.validators

import org.rknown.backend.core.Constraints

import scala.util.{Success, Try}

/**
  * Created by Vaclav Zeman on 29. 8. 2018.
  */
object CommonValidators {

  case class MustBeTrue(code: String = "InvalidCondition", msg: String = "Condition must be true") extends CommonValidator[Boolean] {
    protected def isValid(x: Boolean): Boolean = x
  }

  case class MustBeFalse(code: String = "InvalidCondition", msg: String = "Condition must be false") extends CommonValidator[Boolean] {
    protected def isValid(x: Boolean): Boolean = !x
  }

  case class NonEmptyCollection[T <: Iterable[_]](code: String = "IsEmpty", msg: String = "Collection can not be empty") extends CommonValidator[T] {
    protected def isValid(x: T): Boolean = x.nonEmpty
  }

  case class NonEmptyOption[T <: Option[_]](code: String = "IsEmpty", msg: String = "Option can not be empty") extends CommonValidator[T] {
    protected def isValid(x: T): Boolean = x.nonEmpty
  }

  case class MaxSize[T <: Iterable[_]](maxSize: Int, code: String = "MaxSize", msg: String = "") extends CommonValidator[T] {
    override protected val defaultMsg: String = s"Collection has greater size than max size: $maxSize."

    protected def isValid(x: T): Boolean = x.size <= maxSize
  }

  case class DefaultMaxSize[T <: Iterable[_]](code: String = "MaxSize", msg: String = "") extends Validator[T] {
    def validate(x: T): Try[T] = MaxSize(Constraints.maxResourcesSize, code, msg).validate(x)
  }

  case class NonEmpty(code: String = "IsEmpty", msg: String = "Value can not be empty") extends CommonValidator[String] {
    protected def isValid(x: String): Boolean = x.nonEmpty
  }

  case class IsEmpty(code: String = "NonEmpty", msg: String = "Value must be empty") extends CommonValidator[String] {
    protected def isValid(x: String): Boolean = x.isEmpty
  }

  case class EqualTo[T](value: T, code: String = "EqualTo", msg: String = "") extends CommonValidator[T] {
    override protected val defaultMsg: String = s"Value must equal to $value."

    protected def isValid(x: T): Boolean = x == value
  }

  case class NotEqualTo[T](value: T, code: String = "NotEqualTo", msg: String = "") extends CommonValidator[T] {
    override protected val defaultMsg: String = s"Value must not equal to $value."

    protected def isValid(x: T): Boolean = x != value
  }

  case class GreaterThan[T](value: T, code: String = "GreaterThan", msg: String = "")(implicit n: Numeric[T]) extends CommonValidator[T] {
    override protected val defaultMsg: String = s"Value must be greater than $value."

    protected def isValid(x: T): Boolean = n.gt(x, value)
  }

  case class GreaterThanOrEqualsTo[T](value: T, code: String = "GreaterThanOrEqualsTo", msg: String = "")(implicit n: Numeric[T]) extends CommonValidator[T] {
    override protected val defaultMsg: String = s"Value must be greater than or equals to $value."

    protected def isValid(x: T): Boolean = n.gteq(x, value)
  }

  case class LowerThan[T](value: T, code: String = "LowerThan", msg: String = "")(implicit n: Numeric[T]) extends CommonValidator[T] {
    override protected val defaultMsg: String = s"Value must be lower than $value."

    protected def isValid(x: T): Boolean = n.lt(x, value)
  }

  case class LowerThanOrEqualsTo[T](value: T, code: String = "LowerThanOrEqualsTo", msg: String = "")(implicit n: Numeric[T]) extends CommonValidator[T] {
    override protected val defaultMsg: String = s"Value must be lower than or equals to $value."

    protected def isValid(x: T): Boolean = n.lteq(x, value)
  }

  case class MaxLength(length: Int, code: String = "MaxLength", msg: String = "") extends CommonValidator[String] {
    override protected val defaultMsg: String = s"Max value length is $length characters."

    protected def isValid(x: String): Boolean = x.length <= length
  }

  case class MinLength(length: Int, code: String = "MinLength", msg: String = "") extends CommonValidator[String] {
    override protected val defaultMsg: String = s"Min value length is $length characters."

    protected def isValid(x: String): Boolean = x.length >= length
  }

  case class Length(length: Int, code: String = "Length", msg: String = "") extends CommonValidator[String] {
    override protected val defaultMsg: String = s"The value length is $length characters."

    protected def isValid(x: String): Boolean = x.length == length
  }

  case class NonEmptyMaxLength(length: Int) extends Validator[String] {
    def validate(x: String): Try[String] = (NonEmpty() & MaxLength(length)).validate(x)
  }

  case class DefaultMaxLength(code: String = "MaxLength", msg: String = "") extends Validator[String] {
    def validate(x: String): Try[String] = MaxLength(Constraints.maxNameLength, code, msg).validate(x)
  }

  case class RegExp(regexp: String, code: String = "NotMatched", msg: String = "") extends CommonValidator[String] {
    override protected val defaultMsg: String = s"Value does not match the pattern '$regexp'."

    protected def isValid(x: String): Boolean = x.matches(regexp)
  }

  case object NonEmptyDefaultLength extends Validator[String] {
    def validate(x: String): Try[String] = (NonEmpty() & DefaultMaxLength()).validate(x)
  }

  case object EmailValidator extends Validator[String] {
    def validate(x: String): Try[String] = Validator.validate(x.trim)(
      NonEmpty("InvalidEmail") &
        DefaultMaxLength("InvalidEmail") &
        RegExp("[^\\s@]+@[^\\s@]+\\.[^\\s@]+", "InvalidEmail")
    )
  }

  case class ForAll[T, M[X] <: Iterable[X]]()(implicit validator: Validator[T]) extends Validator[M[T]] {
    def validate(x: M[T]): Try[M[T]] = x.view.map(validator.validate).find(_.isFailure).map(_.map(_ => x)).getOrElse(Success(x))
  }

}