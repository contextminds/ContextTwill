package org.rknown.backend.core.http.marshaller

import org.apache.pekko.http.scaladsl.marshalling.{Marshaller, ToResponseMarshaller}
import org.apache.pekko.http.scaladsl.model.StatusCodes
import org.rknown.backend.core.util.FutureOps.NoData

/**
  * Created by Vaclav Zeman on 24. 8. 2017.
  */
object BooleanToResponseMarshaller {

  implicit val booleanToResponseMarshaller: ToResponseMarshaller[Boolean] = Marshaller.combined((x: Boolean) => if (x) StatusCodes.OK else StatusCodes.BadRequest)

  implicit val unitToResponseMarshaller: ToResponseMarshaller[Unit] = Marshaller.combined((_: Unit) => StatusCodes.OK)

  implicit val noDataToResponseMarshaller: ToResponseMarshaller[NoData] = Marshaller.combined((_: NoData) => StatusCodes.OK)

}