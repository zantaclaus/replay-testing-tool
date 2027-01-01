plugins {
    id("replay.scala3-module")
    id("replay.container-tests")
}

dependencies {
    api(project(":domain"))
    api(libs.parquet)
    api(libs.awsS3)
    implementation(libs.awsApacheClient)
    // parquet-hadoop links against these two jars even when it reads from an InputFile with its own configuration and
    // codec: ParquetReadOptions loads ParquetInputFormat, which extends MapReduce's FileInputFormat, and that loads
    // classes of hadoop-common. Nothing of Hadoop runs, so none of its own dependencies come along.
    api(libs.hadoop.common) { isTransitive = false }
    api(libs.hadoop.mapreduceClientCore) { isTransitive = false }
    testImplementation(project(":domain", "testElements"))
    testImplementation(libs.bundles.hadoopForParquetWriter)
    testImplementation(libs.bundles.minioContainer)
}
