package replay.tool.coverage

import org.jacoco.core.data.ExecutionDataWriter
import org.jacoco.core.instr.Instrumenter
import org.jacoco.core.runtime.{LoggerRuntime, RuntimeData}

import java.io.ByteArrayOutputStream
import java.nio.file.{Files, Path}

object InstrumentedRun:

  /** Runs code of the class files under `classes` with JaCoCo's probes in it, and gives the execution data in the bytes
    * an hour hands to the tool.
    */
  def executionData(classes: Path)(run: ClassLoader => Unit): Array[Byte] =
    val runtime = LoggerRuntime()
    val data = RuntimeData()
    runtime.startup(data)
    val instrumenter = Instrumenter(runtime)
    val instrumented = new ClassLoader(getClass.getClassLoader):
      override def findClass(name: String): Class[?] =
        val file = classes.resolve(name.replace('.', '/') + ".class")
        if !Files.exists(file) then throw ClassNotFoundException(name)
        val bytes = instrumenter.instrument(Files.readAllBytes(file), name)
        defineClass(name, bytes, 0, bytes.length)
    run(instrumented)
    val bytes = ByteArrayOutputStream()
    val writer = ExecutionDataWriter(bytes)
    data.collect(writer, writer, false)
    runtime.shutdown()
    bytes.toByteArray
