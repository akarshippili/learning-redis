import sbt._

object Dependencies {
  lazy val munit = "org.scalameta" %% "munit" % "0.7.29"
  
  // PostgreSQL dependencies
  lazy val slick = "com.typesafe.slick" %% "slick" % "3.4.1"
  lazy val slickHikariCP = "com.typesafe.slick" %% "slick-hikaricp" % "3.4.1"
  lazy val postgresql = "org.postgresql" % "postgresql" % "42.7.2"
}
