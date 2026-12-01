package org.rknown.backend.core.email

import freemarker.cache.NullCacheStorage
import freemarker.core.HTMLOutputFormat
import freemarker.template.{Configuration, Template, TemplateExceptionHandler}
import org.rknown.backend.core.Conf
import spray.json.DefaultJsonProtocol._
import spray.json._

import java.io.{File, StringReader, StringWriter}
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import scala.jdk.CollectionConverters._

/**
  * Created by Vaclav Zeman on 29. 5. 2019.
  */
object EmailTemplate {

  sealed trait ContentType

  object ContentType {

    case object Html extends ContentType {
      override def toString: String = "text/html; charset=UTF-8"
    }

    case object Text extends ContentType {
      override def toString: String = "text/plain; charset=UTF-8"
    }

    def apply(value: String): ContentType = value.trim.toLowerCase match {
      case "text" | "text/plain" => Text
      case _ => Html
    }

  }

  final class Email(text: String, subject: String = "")(implicit ct: ContentType) {
    def contentType: String = ct.toString

    def getSubject: String = subject

    def body: String = text.trim

    override def toString: String = body
  }

  private case class LocaleTemplate(subject: String, template: String)

  private case class Schema(defaultLocale: String,
                            contentType: ContentType,
                            variables: Set[String],
                            locales: Map[String, LocaleTemplate])

  private implicit object ContentTypeJsonFormat extends JsonFormat[ContentType] {
    def write(obj: ContentType): JsValue = JsString(obj match {
      case ContentType.Html => "html"
      case ContentType.Text => "text"
    })

    def read(json: JsValue): ContentType = json match {
      case JsString(value) => ContentType(value)
      case _ => deserializationError("Content type must be a string.")
    }
  }

  private implicit val localeTemplateJsonFormat: RootJsonFormat[LocaleTemplate] = jsonFormat2(LocaleTemplate)
  private implicit val schemaJsonFormat: RootJsonFormat[Schema] = jsonFormat4(Schema)

  private lazy val templatesDir: File = {
    val configured = Conf[String]("cm.email.templates-dir").value
    val file = new File(configured)
    if (file.isAbsolute) file else new File(System.getProperty("user.dir"), configured)
  }

  private lazy val configuration: Configuration = {
    val cfg = new Configuration(Configuration.VERSION_2_3_34)
    cfg.setDirectoryForTemplateLoading(templatesDir)
    cfg.setDefaultEncoding("UTF-8")
    cfg.setLocalizedLookup(false)
    cfg.setTemplateUpdateDelayMilliseconds(0)
    cfg.setCacheStorage(NullCacheStorage.INSTANCE)
    cfg.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER)
    cfg.setLogTemplateExceptions(false)
    cfg.setWrapUncheckedExceptions(true)
    cfg.setOutputFormat(HTMLOutputFormat.INSTANCE)
    cfg.setAutoEscapingPolicy(Configuration.ENABLE_IF_SUPPORTED_AUTO_ESCAPING_POLICY)
    cfg
  }

  def render(name: String, locale: String, values: Map[String, Any]): Email = {
    if (!org.rknown.backend.core.email.Email.enabled) {
      return new Email("")(ContentType.Text)
    }
    val schema = loadSchema(name)
    val localeTemplate = schema.locales
      .get(locale)
      .orElse(schema.locales.get(schema.defaultLocale))
      .getOrElse(throw new IllegalArgumentException(s"Email template '$name' has no locale '$locale' or default locale '${schema.defaultLocale}'."))
    val missingVariables = schema.variables.diff(values.keySet)
    if (missingVariables.nonEmpty) {
      throw new IllegalArgumentException(s"Email template '$name' is missing variables: ${missingVariables.toList.sorted.mkString(", ")}.")
    }
    implicit val contentType: ContentType = schema.contentType
    val model = values.view.mapValues(anyToFreemarkerValue).toMap.asJava
    new Email(renderFile(s"$name/${localeTemplate.template}", model), renderText(s"$name:$locale:subject", localeTemplate.subject, model))
  }

  private def loadSchema(name: String): Schema = {
    val schemaFile = new File(new File(templatesDir, name), "schema.json")
    if (!schemaFile.isFile) {
      throw new IllegalArgumentException(s"Email template schema does not exist: ${schemaFile.getAbsolutePath}")
    }
    val schema = new String(Files.readAllBytes(schemaFile.toPath), StandardCharsets.UTF_8).parseJson.convertTo[Schema]
    if (schema.locales.isEmpty) {
      throw new IllegalArgumentException(s"Email template '$name' has no locales in schema.json.")
    }
    schema
  }

  private def renderFile(templateName: String, model: java.util.Map[String, AnyRef]): String = {
    val writer = new StringWriter()
    configuration.getTemplate(templateName).process(model, writer)
    writer.toString
  }

  private def renderText(templateName: String, templateText: String, model: java.util.Map[String, AnyRef]): String = {
    val writer = new StringWriter()
    new Template(templateName, new StringReader(templateText), configuration).process(model, writer)
    writer.toString.trim
  }

  private def anyToFreemarkerValue(value: Any): AnyRef = value match {
    case null => ""
    case value: AnyRef => value
    case value => value.toString
  }

}
