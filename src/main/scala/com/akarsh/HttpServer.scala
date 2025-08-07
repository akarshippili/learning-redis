package com.akarsh

import akka.actor.{ActorSystem, Props}
import akka.http.scaladsl.Http
import akka.http.scaladsl.model._
import akka.http.scaladsl.server.Directives._
import akka.http.scaladsl.server.Route
import akka.stream.scaladsl.{Sink, Source, Flow}
import akka.stream.{ActorMaterializer, Materializer}
import akka.event.{LoggingAdapter, Logging}
import akka.util.ByteString

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success}
import scala.io.StdIn

// Database models
case class User(id: Int, name: String, email: String)
case class CreateUserRequest(name: String, email: String)

object HttpServer extends App {
  implicit val actorSystem: ActorSystem = ActorSystem("HttpServer")
  implicit val materializer: Materializer = ActorMaterializer()
  implicit val executionContext: ExecutionContext = actorSystem.dispatcher

  val log: LoggingAdapter = Logging(actorSystem, getClass)

  // Simulated database operations with backpressure handling
  class DatabaseService {
    private var users = Map[Int, User](
      1 -> User(1, "John Doe", "john@example.com"),
      2 -> User(2, "Jane Smith", "jane@example.com")
    )
    private var nextId = 3

    // Simulate database latency
    private def simulateDbLatency[T](result: T): Future[T] = {
      Future {
        Thread.sleep(50) // Simulate 50ms database operation
        result
      }
    }

    // Get user by ID - returns Future for non-blocking operation
    def getUserById(id: Int): Future[Option[User]] = {
      simulateDbLatency(users.get(id))
    }

    // Get all users - returns Future for non-blocking operation
    def getAllUsers(): Future[List[User]] = {
      simulateDbLatency(users.values.toList)
    }

    // Create user - returns Future for non-blocking operation
    def createUser(name: String, email: String): Future[User] = {
      val user = User(nextId, name, email)
      simulateDbLatency {
        users = users + (nextId -> user)
        nextId += 1
        user
      }
    }

    // Batch operations with backpressure
    def createUsersBatch(userRequests: List[CreateUserRequest]): Future[List[User]] = {
      Future.sequence(
        userRequests.map(req => createUser(req.name, req.email))
      )
    }
  }

  val dbService = new DatabaseService()

  // Akka Streams flow for processing user requests with backpressure
  val userProcessingFlow: Flow[CreateUserRequest, User, akka.NotUsed] = {
    Flow[CreateUserRequest]
      .mapAsync(parallelism = 4) { request => // Limit concurrent database operations
        log.info(s"Processing user creation request: ${request.name}")
        dbService.createUser(request.name, request.email)
      }
      .map { user =>
        log.info(s"Successfully created user: ${user.name}")
        user
      }
  }

  // Route for getting a single user
  val getUserRoute = path("users" / IntNumber) { userId =>
    get {
      log.info(s"Received request for user ID: $userId")
      
      // Use Future directly for single user lookup
      val userFuture = dbService.getUserById(userId)
      
      onComplete(userFuture) {
        case Success(Some(user)) => 
          complete(s"User: ${user.name} (${user.email})")
        case Success(None) => 
          complete(StatusCodes.NotFound, "User not found")
        case Failure(ex) => 
          log.error(ex, s"Error retrieving user $userId")
          complete(StatusCodes.InternalServerError, "Database error")
      }
    }
  }

  // Route for getting all users with streaming
  val getAllUsersRoute = path("users") {
    get {
      log.info("Received request for all users")
      
      // Use Akka Streams to handle the response with backpressure
      val usersFuture = dbService.getAllUsers()
      
      onComplete(usersFuture) {
        case Success(users) =>
          // Convert to stream for better memory efficiency with large datasets
          val userStream = Source(users)
            .map(user => s"User: ${user.name} (${user.email})")
            .intersperse("[\n  ", ",\n  ", "\n]")
            .map(ByteString(_))
          
          complete(HttpEntity(ContentTypes.`application/json`, userStream))
        case Failure(ex) =>
          log.error(ex, "Error retrieving users")
          complete(StatusCodes.InternalServerError, "Database error")
      }
    }
  }

  // Route for creating a single user
  val createUserRoute = path("users") {
    post {
      formFields("name", "email") { (name, email) =>
        log.info(s"Received user creation request: $name")
        
        // Use Future for non-blocking database operation
        val userFuture = dbService.createUser(name, email)
        
        onComplete(userFuture) {
          case Success(user) =>
            complete(StatusCodes.Created, s"Created user: ${user.name} (ID: ${user.id})")
          case Failure(ex) =>
            log.error(ex, s"Error creating user: $name")
            complete(StatusCodes.InternalServerError, "Database error")
        }
      }
    }
  }

  // Route for batch user creation with Akka Streams and backpressure
  val createUsersBatchRoute = path("users" / "batch") {
    post {
      formFields("names", "emails") { (namesStr, emailsStr) =>
        val names = namesStr.split(",").toList
        val emails = emailsStr.split(",").toList
        val requests = names.zip(emails).map { case (name, email) => 
          CreateUserRequest(name.trim, email.trim) 
        }
        
        log.info(s"Received batch user creation request for ${requests.size} users")
        
        // Use Akka Streams for batch processing with backpressure
        val userStream = Source(requests)
          .via(userProcessingFlow)
          .map(user => s"Created: ${user.name} (ID: ${user.id})")
          .intersperse("[\n  ", ",\n  ", "\n]")
          .map(ByteString(_))
        
        complete(HttpEntity(ContentTypes.`application/json`, userStream))
      }
    }
  }

  // Route for streaming user creation with backpressure
  val streamUsersRoute = path("users" / "stream") {
    post {
      formFields("names", "emails") { (namesStr, emailsStr) =>
        val names = namesStr.split(",").toList
        val emails = emailsStr.split(",").toList
        val requests = names.zip(emails).map { case (name, email) => 
          CreateUserRequest(name.trim, email.trim) 
        }
        
        log.info(s"Received streaming user creation request for ${requests.size} users")
        
        // Process users in a stream with backpressure control
        val userStream = Source(requests)
          .buffer(10, akka.stream.OverflowStrategy.backpressure) // Backpressure buffer
          .via(userProcessingFlow)
          .map(user => s"Created: ${user.name} (ID: ${user.id})")
          .intersperse("[\n  ", ",\n  ", "\n]")
          .map(ByteString(_))
        
        complete(HttpEntity(ContentTypes.`application/json`, userStream))
      }
    }
  }

  // Health check route
  val healthRoute = path("health") {
    get {
      complete(HttpEntity(ContentTypes.`text/plain(UTF-8)`, "OK"))
    }
  }

  // Combine all routes
  val allRoutes = 
    getUserRoute ~
    getAllUsersRoute ~
    createUserRoute ~
    createUsersBatchRoute ~
    streamUsersRoute ~
    healthRoute

  // Start the server
  val bindingFuture = Http().newServerAt("localhost", 8080).bind(allRoutes)
  
  bindingFuture.onComplete {
    case Success(binding) =>
      log.info(s"Server online at http://localhost:8080")
      log.info("Available endpoints:")
      log.info("  GET  /health - Health check")
      log.info("  GET  /users/{id} - Get user by ID")
      log.info("  GET  /users - Get all users")
      log.info("  POST /users - Create single user (form: name, email)")
      log.info("  POST /users/batch - Create users in batch (form: names, emails)")
      log.info("  POST /users/stream - Create users with streaming (form: names, emails)")
    case Failure(e) =>
      log.error(e, "Server failed to start")
      actorSystem.terminate()
  }

  // Graceful shutdown
  StdIn.readLine("Press RETURN to stop...")
  bindingFuture
    .flatMap(_.unbind())
    .onComplete(_ => actorSystem.terminate())
}
