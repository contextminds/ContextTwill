package org.rknown.backend.core.http.util

import java.util.concurrent.atomic.AtomicInteger

sealed trait ConcurrentRequestsCounter {
  def start(): Unit

  def end(): Unit

  def value: Int
}

object ConcurrentRequestsCounter {

  private class Simple extends ConcurrentRequestsCounter {
    private val counter = new AtomicInteger(0)

    def start(): Unit = counter.incrementAndGet()

    def end(): Unit = counter.decrementAndGet()

    def value: Int = counter.get()
  }

  private object Empty extends ConcurrentRequestsCounter {
    def start(): Unit = ()

    def end(): Unit = ()

    def value: Int = 0
  }

  def create(): ConcurrentRequestsCounter = new Simple

  def empty: ConcurrentRequestsCounter = Empty

}