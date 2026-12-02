ThisBuild / scalaVersion := "3.10.1"
ThisBuild / organization := "com.github.sideeffffect"

lazy val root = (project in file("."))
  .settings(
    name := "scala-reactors",
    scalacOptions ++= Seq("-deprecation", "-feature", "-unchecked", "-Wunused:all", "-Werror"),
    libraryDependencies += "org.scalameta" %% "munit" % "1.3.6" % Test
  )
