package org.rknown.backend.core.email

import com.typesafe.config.ConfigException
import com.typesafe.scalalogging.Logger
import org.rknown.backend.core.Conf
import org.rknown.backend.core.email.Email._

import java.io.{BufferedInputStream, InputStream, OutputStream}
import javax.activation.{DataHandler, DataSource}
import javax.mail.internet.{InternetAddress, MimeBodyPart, MimeMessage, MimeMultipart}
import javax.mail.{Message, Session}
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 29. 5. 2019.
  */
class Email private(from: Address, to: Address, body: Body, attachments: Iterable[Attachment]) {

  private def makeMessage: MimeMessage = {
    val props = System.getProperties
    props.put("mail.transport.protocol", "smtp")
    props.put("mail.smtp.port", "587")
    props.put("mail.smtp.starttls.enable", "true")
    props.put("mail.smtp.auth", "true")
    val session = Session.getDefaultInstance(props)
    val msg = new MimeMessage(session)
    msg.setFrom(from)
    msg.setRecipient(Message.RecipientType.TO, to)
    msg.setSubject(body.subject, "UTF-8")
    msg
  }

  private def collectAttachments(it: Iterator[Attachment], bodyParts: collection.mutable.ListBuffer[MimeBodyPart]): Unit = {
    if (it.hasNext) {
      it.next().use(x => collectAttachments(it, bodyParts += x))
    } else {
      if (bodyParts.isEmpty) {
        sendSimply()
      } else {
        sendWithAttachments(bodyParts.toList)
      }
    }
  }

  private def sendWithAttachments(bodyParts: List[MimeBodyPart]): Unit = {
    val message = makeMessage
    val multipart = new MimeMultipart("related")
    val messageBodyPart = new MimeBodyPart
    messageBodyPart.setContent(body.text, body.contentType)
    multipart.addBodyPart(messageBodyPart)
    for (bodyPart <- bodyParts) {
      multipart.addBodyPart(bodyPart)
    }
    message.setContent(multipart)
    sendMessage(message)
  }

  private def sendSimply(): Unit = {
    val message = makeMessage
    message.setContent(body.text, body.contentType)
    sendMessage(message)
  }

  private def sendMessage(message: MimeMessage): Unit = {
    Email.synchronized {
      // Create a transport.
      val transport = message.getSession.getTransport
      // Send the message.
      try {
        // Connect to Amazon SES using the SMTP username and password you specified above.
        transport.connect(host, smtpUser, smtpPassword)
        // Send the email.
        transport.sendMessage(message, message.getAllRecipients)
      } finally {
        // Close and terminate the connection.
        transport.close()
      }
    }
  }

  def send(): Unit = {
    if (!enabled) {
      return
    }
    if (test) {
      logger.info(s"Sent email '${body.subject}' to ${to.email}:\n${body.text}")
    } else {
      if (logger.underlying.isTraceEnabled) {
        logger.trace(s"Sent email '${body.subject}' to ${to.email}:\n${body.text}")
      }
      collectAttachments(attachments.iterator, collection.mutable.ListBuffer.empty)
    }
  }

}

object Email {

  private val logger = Logger[Email]

  val enabled: Boolean = Conf[Boolean]("cm.email.enabled").value
  private val test = enabled && Conf[Boolean]("cm.email.test").value

  private def smtpSetting(path: String): String = {
    val value = Conf[String](path).toOption.getOrElse("")
    if (enabled && !test && value.trim.isEmpty) {
      throw new ConfigException.BadValue(path, "A non-empty value is required when email is enabled and test mode is disabled.")
    }
    value
  }

  private val host = smtpSetting("cm.email.host")
  private val mainEmail = smtpSetting("cm.email.main-address")
  private val mainName = Conf[String]("cm.email.main-name").toOption.getOrElse("")
  private val smtpUser = smtpSetting("cm.email.smtp-user")
  private val smtpPassword = smtpSetting("cm.email.smtp-password")

  // Calling this method initializes this object and validates SMTP settings before services start.
  def validateConfiguration(): Unit = ()

  final class Attachment(name: String, contentType: String, inputStreamBuilder: => InputStream) {
    def use[T](f: MimeBodyPart => T): T = {
      val mimeBodyPart = new MimeBodyPart()
      //mimeBodyPart.addHeader("Content-Type", contentType.value)
      mimeBodyPart.setContentID(name)
      mimeBodyPart.setFileName(name)
      mimeBodyPart.setDataHandler(new DataHandler(new DataSource {
        def getInputStream: InputStream = new BufferedInputStream(inputStreamBuilder)

        def getOutputStream: OutputStream = ???

        def getContentType: String = contentType

        def getName: String = name
      }))
      f(mimeBodyPart)
    }
  }

  case class Address(name: String, email: String)

  object Address {
    def apply(email: String): Address = new Address("", email)

    def default: Address = new Address(mainName, mainEmail)
  }

  case class Body(subject: String, text: String, contentType: String)

  object Body {
    def apply(subject: String, text: String): Body = new Body(subject, text, "text/html; charset=UTF-8")
  }

  implicit def addressToInternetAddress(address: Address): InternetAddress = if (address.name.isEmpty) {
    new InternetAddress(address.email)
  } else {
    new InternetAddress(address.email, address.name, "UTF-8")
  }

  implicit def stringToAddress(email: String): Address = Address(email)

  implicit def emailTemplateToBody(body: EmailTemplate.Email): Body = Body(body.getSubject, body.body, body.contentType)

  def apply(from: Address, to: Address, body: Body, attachments: Attachment*): Email = new Email(from, to, body, attachments)

  implicit class PimpedEmailTemplate(emailTemplate: EmailTemplate.Email) {
    def sendEmail(from: Address, to: Address, attachments: Attachment*): Unit = apply(from, to, emailTemplate, attachments: _*).send()
  }

}
