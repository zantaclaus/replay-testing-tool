package replay.tool.coverage

import replay.tool.coverage.CompiledClass.Method

/** The methods scalac writes for a case class, a case object or an object. They hold no code of the handler's author,
  * so whether they ran says nothing of the lines they stand on.
  *
  * A name alone does not tell: an author may write a `toString` or an `apply` too. What scalac writes starts on the
  * line that declares the class, and in the class file it follows every method the author wrote in the body. The rule
  * was read from the class files of Scala 2.13 and 2.12. Scala 3 writes its methods in another order, so of its case
  * classes nothing is left out.
  *
  * The rule errs where the author wrote one of these on the very line that declares the case class: a `copy`, a
  * `productPrefix`, a `productElementName`, a `productElementNames`, or an `apply`, `unapply`, `unapplySeq` or
  * `toString` of the companion. So it does for a `writeReplace` or a `readResolve` on the line of its object. They are
  * taken for generated.
  */
private[coverage] object GeneratedMethods:

  /** A method, by what tells it from every other: overloads differ in their descriptor. */
  final case class Id(className: String, name: String, descriptor: String)

  /** @param classes
    *   with each case class its companion, as a jar has them
    */
  def of(classes: List[CompiledClass]): Set[Id] =
    val byName = classes.map(compiled => compiled.name -> compiled).toMap
    val ofCaseClasses =
      for
        caseClass <- classes
        line <- declarationLine(caseClass).toList
        // By name, not by line: any object may hold a method that starts with a case class of its own.
        companion = byName.get(s"${caseClass.name}$$").toList
        generated <- ids(caseClass, ofCaseClass(caseClass, line) ++ companion.flatMap(ofValueClass(caseClass, _))) ++
          companion.flatMap(compiled => ids(compiled, ofCompanion(compiled, line)))
      yield generated
    (ofCaseClasses ++ classes.flatMap(compiled => ids(compiled, serializing(compiled)))).toSet

  private def ids(compiled: CompiledClass, methods: List[Method]): List[Id] =
    methods.map(method => Id(compiled.name, method.name, method.descriptor))

  /** The line that declares a case class or a case object; none for any other class. A class whose author wrote the
    * methods of `Product` by hand has them on lines of their own. Scala 2 writes the constructor after them, and Scala
    * 3 before.
    */
  private def declarationLine(compiled: CompiledClass): Option[Int] =
    val beforeConstructor = compiled.methods.takeWhile(_.name != "<init>")
    def lineOf(name: String) = beforeConstructor.find(_.name == name).flatMap(_.line)
    primaryConstructor(compiled)
      .flatMap(_.line)
      .filter(line => lineOf("productArity").contains(line) && lineOf("productElement").contains(line))

  /** scalac writes the constructor of the declaration before those of the body. */
  private def primaryConstructor(compiled: CompiledClass): Option[Method] = compiled.methods.find(_.name == "<init>")

  private def ofCaseClass(compiled: CompiledClass, line: Int): List[Method] =
    productMembers(line, compiled.methods.filterNot(isExtension)) ++ parameterAccessors(compiled)

  /** The code of a class that extends `AnyVal` is in its companion, under names with an ending of their own. The class
    * may have a static method of the same name for each.
    */
  private def isExtension(method: Method): Boolean = method.name.endsWith("$extension")

  /** Of a case class that extends `AnyVal`, the methods that only call the code in the companion, and the constructor,
    * in which the language allows no code. They run only where a value is boxed.
    */
  private def ofValueClass(caseClass: CompiledClass, companion: CompiledClass): List[Method] =
    val inCompanion = companion.methods.filter(isExtension).map(memberName).toSet
    if inCompanion.isEmpty then Nil
    else primaryConstructor(caseClass).toList ++ caseClass.methods.filter(method => inCompanion(method.name))

  private def memberName(method: Method): String = method.name.stripSuffix("$extension")

  private val beforeArity = Set("copy", "productPrefix", "productElementName", "productElementNames")
  private val fromArityOn = Set(
    "productArity",
    "productElement",
    "productElementName",
    "productIterator",
    "canEqual",
    "hashCode",
    "toString",
    "equals"
  )

  /** `productArity` parts the class file: a `toString`, `equals` or `hashCode` before it was written by the author,
    * even on the line of the declaration, and one after it by scalac.
    */
  private def productMembers(line: Int, methods: List[Method]): List[Method] =
    val (before, from) = methods.span(memberName(_) != "productArity")
    def written(names: Set[String])(method: Method) = method.line.contains(line) && names(memberName(method))
    val copied = before.exists(written(Set("copy")))
    // Each default of a generated copy stands on the line of its parameter.
    val copyDefaults = before.filter(method => copied && memberName(method).startsWith("copy$default$"))
    before.filter(written(beforeArity)) ++ copyDefaults ++ from.filter(written(fromArityOn))

  /** No method of the body can share the name of a parameter: it would not compile. A private parameter that other
    * classes read has an accessor whose name is made longer, with the class before it or `$access$<n>` behind it.
    */
  private def parameterAccessors(compiled: CompiledClass): List[Method] =
    val parameters = primaryConstructor(compiled).toList.flatMap(_.parameters).toSet
    val expanded = compiled.name.replace('/', '$') + "$$"
    compiled.methods.filter: method =>
      method.descriptor.startsWith("()") &&
        parameters(method.name.stripPrefix(expanded).replaceFirst("""\$access\$\d+$""", ""))

  private val companionMembers = Set("apply", "unapply", "unapplySeq", "toString", "<init>", "<clinit>")

  /** What scalac adds to a companion is on the line of its class, and what the author wrote there is on the lines of
    * the object. A companion that is not in the source is on the line of its class as a whole, its constructor too.
    *
    * @param line
    *   the line that declares the case class
    */
  private def ofCompanion(compiled: CompiledClass, line: Int): List[Method] =
    compiled.methods.filter(method => companionMembers(method.name) && method.line.contains(line)) ++
      productMembers(line, compiled.methods.filter(isExtension))

  private val serialization = Set("writeReplace", "readResolve")

  /** Of an object, what scalac writes for Java's serialization: on the line of the constructor. */
  private def serializing(compiled: CompiledClass): List[Method] =
    val line = primaryConstructor(compiled).flatMap(_.line)
    if !compiled.name.endsWith("$") then Nil
    else compiled.methods.filter(method => serialization(method.name) && method.line.nonEmpty && method.line == line)
