package replay.tool.coverage

import org.objectweb.asm.ClassReader
import org.objectweb.asm.tree.{ClassNode, LineNumberNode, MethodNode}
import replay.tool.coverage.CompiledClass.Method

import scala.jdk.CollectionConverters.*

/** What a class file says of the source it was compiled from.
  *
  * @param name
  *   as the class file has it, such as `com/example/allocation/LineState$`
  * @param methods
  *   in the order of the class file
  */
private[coverage] final case class CompiledClass(name: String, methods: List[Method])

private[coverage] object CompiledClass:

  /** @param parameters
    *   the names of the parameters, where the class file has them
    * @param line
    *   the first line of its code; none when the class file names no line
    */
  final case class Method(name: String, descriptor: String, parameters: List[String], line: Option[Int])

  def read(classFile: Array[Byte]): CompiledClass =
    val node = ClassNode()
    ClassReader(classFile).accept(node, ClassReader.SKIP_FRAMES)
    CompiledClass(node.name, node.methods.asScala.toList.map(method))

  private def method(node: MethodNode): Method =
    Method(
      name = node.name,
      descriptor = node.desc,
      parameters = Option(node.parameters).toList.flatMap(_.asScala).map(_.name),
      line = node.instructions.iterator.asScala.collect { case line: LineNumberNode => line.line }.minOption
    )
