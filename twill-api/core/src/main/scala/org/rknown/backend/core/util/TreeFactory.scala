package org.rknown.backend.core.util

import org.rknown.backend.core.serialization.{Deserializer, SerializationSize, Serializer}
import org.rknown.backend.core.util.TreeFactory.TraversalTrace.{PreOrder, TraversalTrace}

import java.io.{InputStream, OutputStream}
import scala.annotation.tailrec
import scala.collection.{Factory, mutable}

trait TreeFactory[T, Col[M] <: Iterable[M]] {
  sealed trait Tree {
    def value: T

    def children: Col[Tree]

    def withChildren(children: Col[Tree]): Tree

    private def toStringTree(space: String): String = s"$space- $value${if (children.isEmpty) "" else s"\n${children.iterator.map(_.toStringTree(s"$space ")).mkString("\n")}"}"

    override def toString: String = toStringTree("")

    def dfs(traversalTrace: TraversalTrace = PreOrder, stepDeeper: (Tree, Int) => Boolean = (_, _) => true): Iterator[(Tree, Int)] = {
      if (stepDeeper(this, 1)) {
        val stack: collection.mutable.Stack[(Tree, Iterator[Tree])] = collection.mutable.Stack(this -> this.children.iterator)
        var cur: Option[(Tree, Int)] = None

        val nextLoader: () => Unit = if (traversalTrace == PreOrder) {
          cur = Option(this -> 1)

          @tailrec
          def preOrderLoader(): Unit = {
            if (stack.nonEmpty) {
              val children = stack.top._2
              if (children.isEmpty) {
                stack.pop()
                preOrderLoader()
              } else {
                val child = children.next()
                if (stepDeeper(child, stack.length + 1)) {
                  stack.push(child -> child.children.iterator)
                  cur = Some(child -> stack.length)
                } else {
                  preOrderLoader()
                }
              }
            }
          }

          preOrderLoader _
        } else {
          @tailrec
          def postOrderLoader(): Unit = {
            if (stack.nonEmpty) {
              val children = stack.top._2
              if (children.isEmpty) {
                cur = Some(stack.pop()._1 -> (stack.length + 1))
              } else {
                val child = children.next()
                if (stepDeeper(child, stack.length + 1)) {
                  stack.push(child -> child.children.iterator)
                  postOrderLoader()
                } else {
                  postOrderLoader()
                }
              }
            }
          }

          postOrderLoader _
        }

        new Iterator[(Tree, Int)] {
          def hasNext: Boolean = {
            if (cur.isEmpty) {
              nextLoader()
            }
            cur.isDefined
          }

          def next(): (Tree, Int) = try {
            cur.getOrElse(if (hasNext) cur.get else Iterator.empty.next())
          } finally {
            cur = None
          }
        }
      } else {
        Iterator.empty
      }
    }
  }

  protected def emptyTree: Col[Tree]

  case class Root(children: Col[Tree]) {
    override def toString: String = children.mkString("\n")

    def dfs(traversalTrace: TraversalTrace = PreOrder, stepDeeper: (Tree, Int) => Boolean = (_, _) => true): Iterator[(Tree, Int)] = {
      children.iterator.flatMap(_.dfs(traversalTrace, stepDeeper))
    }

    def serializeToOutputStream(builder: => OutputStream)(implicit valueSerializer: Serializer[T], valueSerializationSize: SerializationSize[T]): Unit = Serializer.serializeToOutputStream[(T, Int)](builder) { writer =>
      dfs().foreach(x => writer.write(x._1.value, x._2))
    }
  }

  case class ComplexNode(value: T, children: Col[Tree]) extends Tree {
    final def withChildren(children: Col[Tree]): Tree = if (children.isEmpty) SimpleNode(value) else ComplexNode(value, children)
  }

  case class SimpleNode(value: T) extends Tree {
    final def children: Col[Tree] = emptyTree

    final def withChildren(children: Col[Tree]): Tree = if (children.isEmpty) this else ComplexNode(value, children)
  }

  def unapply(tree: Tree): Option[(T, Col[Tree])] = Some(tree.value, tree.children)

  def from(inputStream: => InputStream)(implicit factory: Factory[Tree, Col[Tree]], valueDeserializer: Deserializer[T], valueSerializationSize: SerializationSize[T]): Root = Deserializer.deserializeFromInputStream[(T, Int), Root](inputStream) { reader =>
    class MutableNode(val value: T, val output: mutable.Builder[Tree, Col[Tree]]) {
      def this(value: T) = this(value, factory.newBuilder)

      def toTree: Tree = {
        val children = output.result()
        if (children.isEmpty) SimpleNode(value) else ComplexNode(value, children)
      }
    }

    val result = factory.newBuilder
    val stack: collection.mutable.Stack[MutableNode] = collection.mutable.Stack.empty

    for ((value, level) <- Iterator.continually(reader.read()).takeWhile(_.isDefined).map(_.get)) {
      val node = new MutableNode(value)
      if (stack.isEmpty) {
        stack.push(node)
      } else {
        for ((parentNode, parentLevel) <- Iterator.continually(stack.top -> stack.length).takeWhile(x => x._1 != node)) {
          if (level > parentLevel) {
            stack.push(node)
          } else if (level <= parentLevel) {
            stack.pop()
            if (stack.isEmpty) {
              stack.push(node)
              result.addOne(parentNode.toTree)
            } else {
              stack.top.output.addOne(parentNode.toTree)
            }
          }
        }
      }
    }
    Iterator.continually(if (stack.isEmpty) None else Some(stack.pop())).takeWhile(_.isDefined).map(_.get).reduceLeftOption { (child, parent) =>
      parent.output.addOne(child.toTree)
      parent
    }.map(_.toTree).foreach(result.addOne)

    Root(result.result())
  }

  def from[I](root: I)(transformItem: I => (T, Iterator[I]))(mapper: (T, Col[Tree]) => T)(implicit factory: Factory[Tree, Col[Tree]]): Root = {
    class MutableNode(val value: T, val input: Iterator[I], val output: mutable.Builder[Tree, Col[Tree]]) {
      def this(value: T, input: Iterator[I]) = this(value, input, factory.newBuilder)
    }

    val (rootValue, rootChildren) = transformItem(root)
    val stack: collection.mutable.Stack[MutableNode] = collection.mutable.Stack(new MutableNode(rootValue, rootChildren))

    @tailrec
    def fillTree(): Tree = {
      val x = stack.top
      if (x.input.isEmpty) {
        val result = {
          val children = x.output.result()
          if (children.isEmpty) SimpleNode(mapper(x.value, children)) else ComplexNode(mapper(x.value, children), children)
        }
        stack.pop()
        if (stack.isEmpty) {
          result
        } else {
          stack.top.output.addOne(result)
          fillTree()
        }
      } else {
        val (value, children) = transformItem(x.input.next())
        if (children.isEmpty) {
          x.output.addOne(SimpleNode(value))
        } else {
          stack.push(new MutableNode(value, children))
        }
        fillTree()
      }
    }

    Root(fillTree().children)
  }

}

object TreeFactory {

  object TraversalTrace extends Enumeration {
    type TraversalTrace = Value
    val PreOrder, PostOrder = Value
  }

}