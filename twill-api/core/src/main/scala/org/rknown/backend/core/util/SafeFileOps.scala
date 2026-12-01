package org.rknown.backend.core.util

import java.io._
import java.nio.channels.{Channels, FileLock}
import java.nio.file.Files
import java.util.concurrent.locks.ReentrantReadWriteLock
import scala.collection.concurrent.TrieMap
import scala.language.{postfixOps, reflectiveCalls}
import scala.util.hashing.{MurmurHash3, byteswap32}

/**
  * Created by Vaclav Zeman on 26. 9. 2018.
  */
object SafeFileOps {

  private val lockMap: TrieMap[String, LockManager] = TrieMap.empty

  def getFileOrCreate(path: String): File = getFileOrCreate(path, false)

  def getFileOrCreate(path: String, rewrite: Boolean): File = getFileOrCreate(new File(path), rewrite)

  def getFileOrCreate(file: File): File = getFileOrCreate(file, false)

  def getFileOrCreate(file: File, rewrite: Boolean): File = {
    getDirOrCreate(file.getParentFile)
    if (rewrite && file.isFile) {
      file.delete()
    }
    file.createNewFile()
    file
  }

  def getDirOrCreate(file: File): File = {
    if (!file.isDirectory) file.mkdirs()
    file
  }

  def getDirOrCreate(parent: File, path: String): File = getDirOrCreate(new File(parent, path))

  def getDirOrCreate(path: String): File = getDirOrCreate(new File(path))

  class FileStorage(dir: File, depth: Int, folders: Int) {
    private val seeds = Iterator.iterate(1687945546)(byteswap32).take(depth).toList

    def file(name: String): File = {
      val path = seeds.iterator.map(seed => math.abs(MurmurHash3.stringHash(name, seed) % folders)).mkString("/")
      new File(dir, s"$path/$name")
    }
  }

  private class NonClosableOutputStream(os: OutputStream) extends OutputStream {
    def write(b: Int): Unit = os.write(b)

    override def write(b: Array[Byte]): Unit = os.write(b)

    override def write(b: Array[Byte], off: Int, len: Int): Unit = os.write(b, off, len)

    override def flush(): Unit = os.flush()

    override def close(): Unit = {}
  }

  sealed trait LockedFile {
    def delete(): Unit

    def write[T](f: OutputStream => T): T

    def read[T](f: InputStream => T): T
  }

  private sealed trait CloseableLockedFile extends LockedFile with Closeable

  private class CommonLockedFile(file: File) extends CloseableLockedFile {
    private val mlock = new ReentrantReadWriteLock()
    @volatile private var _channel = if (file.isFile) Some(new RandomAccessFile(file, "rw").getChannel) else None
    private var _activeReaders = 0
    private var _readingLock: Option[FileLock] = None

    private def getOrCreateChannel() = _channel match {
      case Some(value) => value
      case None =>
        val newChannel = new RandomAccessFile(file, "rw").getChannel
        _channel = Some(newChannel)
        newChannel
    }

    def close(): Unit = {
      _channel.foreach(_.close())
    }

    def delete(): Unit = {
      val wLock = mlock.writeLock()
      //if some thread is writing or reading we are waiting for in this place
      wLock.lock()
      //in this place the current thread has EXCLUSIVE ACCESS to the channel
      try {
        _channel match {
          case Some(channel) =>
            //we lock the channel, because we do not want to delete the file if any other process uses it
            channel.lock()
            //after locked we close the channel in order to delete the file (if the channel is opened we can not delete it)
            channel.close()
            try {
              Files.delete(file.toPath)
            } finally {
              //channel is closed we need to remove it from memory
              _channel = None
            }
          case None =>
        }
      } finally {
        wLock.unlock()
      }
    }

    def write[T](f: OutputStream => T): T = {
      val wLock = mlock.writeLock()
      //if some thread is writing or reading we are waiting for in this place
      wLock.lock()
      //in this place the current thread has EXCLUSIVE ACCESS to the channel
      try {
        //if file has been deleted we create a new channel
        val channel = getOrCreateChannel()
        //since we have the exlusive access we can lock the channel, because noone can lock the channel except me
        val flock = channel.lock()
        try {
          channel.truncate(0L)
          f(new NonClosableOutputStream(Channels.newOutputStream(channel)))
        } finally {
          flock.release()
        }
      } finally {
        wLock.unlock()
      }
    }

    def read[T](f: InputStream => T): T = {
      val rLock = mlock.readLock()
      //if some thread is writing then we are waiting for release the lock
      rLock.lock()
      //in this place the current thread has SHARED ACCESS to the channel, but only for READING
      try {
        //for one channel we can have only on FileLock (otherwise Overlapping exception is thrown)
        //therefore we need to observe all concurrent activeReaders (first reader creates a FileLock, and last reader releases it)
        this.synchronized {
          _activeReaders += 1
          if (_readingLock.isEmpty) _channel.foreach(channel => _readingLock = Some(channel.lock(0L, Long.MaxValue, true)))
        }
        //if channel is empty (it means that file has been deleted) we return empty stream (no data)
        val is = if (_channel.isEmpty) InputStream.nullInputStream() else new FileInputStream(file)
        try {
          f(is)
        } finally {
          is.close()
        }
      } finally {
        try {
          //last reader releases the FileLock
          this.synchronized {
            _activeReaders -= 1
            if (_activeReaders <= 0) {
              _activeReaders = 0
              try {
                _readingLock.foreach(_.release())
              } finally {
                _readingLock = None
              }
            }
          }
        } finally {
          rLock.unlock()
        }
      }
    }
  }

  private class LockManager(lockBuilder: => CloseableLockedFile, release: LockManager => Unit) {
    private var activeThreads = 0

    private lazy val lock = lockBuilder

    /**
      * If no active threads are waiting or connected to the lock, then the lock is disabled and released from lockMap
      *
      * @return
      */
    def useLock[A](f: LockedFile => A): Option[A] = {
      val isValid = this.synchronized {
        if (activeThreads < 0) {
          false
        } else {
          activeThreads += 1
          true
        }
      }
      if (!isValid) {
        None
      } else {
        try {
          Some(f(lock))
        } finally {
          this.synchronized {
            activeThreads -= 1
            if (activeThreads <= 0) {
              activeThreads = -1
              lock.close()
              release(this)
            }
          }
        }
      }
    }
  }

  @scala.annotation.tailrec
  def synchronizedIO[T](file: File)(f: LockedFile => T): T = {
    val key = file.getAbsolutePath
    lockMap.get(key) match {
      case Some(lm) =>
        lm.useLock(f) match {
          case Some(x) => x
          case None => synchronizedIO(file)(f)
        }
      case None =>
        val lm = new LockManager(new CommonLockedFile(file), lm => lockMap.remove(key, lm))
        lockMap.putIfAbsent(key, lm)
        synchronizedIO(file)(f)
    }
  }

}