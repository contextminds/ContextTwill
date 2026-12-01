package org.rknown.backend.data.repository.index

import org.rknown.backend.core.util.PersistentIndex.Value
import org.rknown.backend.core.util.{PersistentIndex, PersistentIndexBlocking}
import org.rknown.backend.data.repository.GraphItem
import org.rknown.backend.data.repository.persistent.PersistentGraphRepository

/**
  * Created by Vaclav Zeman on 30. 7. 2020.
  */
object GraphIndex extends PersistentIndexBlocking[Long, Value[GraphItem]] {
  protected def isValuePersisted(v: Value[GraphItem]): Boolean = false

  protected def isMissingKeyPersisted(k: Long): Boolean = true

  protected def valueLastAccess(v: Value[GraphItem]): Long = v.lastAccess

  protected def deletedValue: Value[GraphItem] = Value.deleted

  protected def loadFromDisk(k: Long): Some[Option[PersistentIndex.FetchedValue[Value[GraphItem]]]] = Some(PersistentGraphRepository.getGraph(k))

  protected def saveToDisk(k: Long, v: Value[GraphItem]): Some[Option[Value[GraphItem]]] = Some(None)
}
