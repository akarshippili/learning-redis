package com.akarsh

import akka.actor.{ActorSystem, Props}
import scala.io.StdIn
import akka.http.scaladsl.Http
import akka.http.scaladsl.model._
import akka.http.scaladsl.server.Directives._
import akka.http.scaladsl.server.Route.seal
import scala.concurrent.ExecutionContext
import scala.util.{Failure, Success}
import akka.event.{LoggingAdapter, Logging}

object HttpServer extends App {
    implicit val actorSystem: ActorSystem = ActorSystem("HttpServer")
    implicit val executionContext: ExecutionContext = actorSystem.dispatcher

    val log: LoggingAdapter = Logging(actorSystem, getClass)
    val lookup = scala.collection.mutable.Map[String, String]("1" -> "2")

    val helloRoute = path("hello") {
        get {
            complete(HttpEntity(ContentTypes.`text/html(UTF-8)`, "<h1>Hello, World!</h1>"))
        }
    }

    val lookupRoute = path("lookup") {
        get {
            parameter("key") {
                
                key => complete(HttpEntity(ContentTypes.`text/plain(UTF-8)`, lookup.getOrElse(key, "Not found")))
            }
        } ~
        post {
            parameter("key", "value") {
                (key, value) => {
                    log.info(s"got a post request for key:$key, value: $value")
                    lookup.put(key, value)
                    complete(HttpEntity(ContentTypes.`text/plain(UTF-8)`, "OK"))
                }
            }
        }
    }

    val allRoutes = helloRoute ~ lookupRoute

    val bindingFuture = Http().newServerAt("localhost", 8080).bind(allRoutes)
    bindingFuture.onComplete {
        case Success(binding) =>
            log.info(s"Server online at http://localhost:8080")
        case Failure(e) =>
            log.info(s"Server failed to start: $e")
            actorSystem.terminate()
    }

    StdIn.readLine()
    bindingFuture
      .flatMap(_.unbind())
      .onComplete(_ => actorSystem.terminate())
}
