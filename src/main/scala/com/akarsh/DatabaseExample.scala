package com.akarsh

import akka.actor.ActorSystem
import akka.http.scaladsl.Http
import akka.http.scaladsl.model._
import akka.http.scaladsl.server.Directives._
import akka.stream.scaladsl.{Sink, Source, Flow}
import akka.stream.{ActorMaterializer, Materializer}
import akka.event.{LoggingAdapter, Logging}
import akka.util.ByteString

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success}
import scala.io.StdIn
import scala.util.Random

// Database models
case class UserWithTimeStamp(id: Int, name: String, email: String, createdAt: java.sql.Timestamp)

object DatabaseExample extends App {
  implicit val actorSystem: ActorSystem = ActorSystem("DatabaseExample")
  implicit val materializer: Materializer = ActorMaterializer()
  implicit val executionContext: ExecutionContext = actorSystem.dispatcher

  val log: LoggingAdapter = Logging(actorSystem, getClass)

  // Simulated database service with realistic latency
  class DatabaseService {
    private var users = Map[Int, UserWithTimeStamp](
      1 -> UserWithTimeStamp(1, "John Doe", "john@example.com", new java.sql.Timestamp(System.currentTimeMillis() - 86400000)),
      2 -> UserWithTimeStamp(2, "Jane Smith", "jane@example.com", new java.sql.Timestamp(System.currentTimeMillis() - 43200000))
    )
    private var nextId = 3

    // Simulate database latency with configurable delay
    private def simulateDbLatency[T](result: T, delayMs: Int = 50): Future[T] = {
      Future {
        Thread.sleep(delayMs) // Simulate database operation time
        result
      }
    }

    // Create user with non-blocking database operation
    def createUser(name: String, email: String): Future[UserWithTimeStamp] = {
      val now = new java.sql.Timestamp(System.currentTimeMillis())
      val user = UserWithTimeStamp(nextId, name, email, now)
      
      simulateDbLatency {
        users = users + (nextId -> user)
        nextId += 1
        user
      }
    }

    // Get user by ID with non-blocking database operation
    def getUserById(id: Int): Future[Option[UserWithTimeStamp]] = {
      simulateDbLatency(users.get(id))
    }

    // Get all users with streaming support
    def getAllUsers(): Future[List[UserWithTimeStamp]] = {
      simulateDbLatency(users.values.toList)
    }

    // Stream users with pagination for large datasets
    def streamUsers(limit: Int = 100, offset: Int = 0): Source[UserWithTimeStamp, akka.NotUsed] = {
      val userList = users.values.toList.drop(offset).take(limit)
      Source(userList)
        .mapAsync(parallelism = 1) { user =>
          simulateDbLatency(user, 10) // Simulate individual record fetch time
        }
    }

    // Search users with streaming
    def searchUsers(searchTerm: String): Source[UserWithTimeStamp, akka.NotUsed] = {
      val matchingUsers = users.values.filter(_.name.toLowerCase.contains(searchTerm.toLowerCase)).toList
      Source(matchingUsers)
        .mapAsync(parallelism = 1) { user =>
          simulateDbLatency(user, 10) // Simulate search result processing
        }
    }

    // Batch operations with transaction simulation
    def createUsersBatch(userRequests: List[(String, String)]): Future[List[UserWithTimeStamp]] = {
      val now = new java.sql.Timestamp(System.currentTimeMillis())
      
      // Simulate transaction with longer delay for batch operations
      simulateDbLatency(
        userRequests.map { case (name, email) =>
          val user = UserWithTimeStamp(nextId, name, email, now)
          users = users + (nextId -> user)
          nextId += 1
          user
        },
        delayMs = 100
      ) // Longer delay for batch operations
    }
  }

  val dbService = new DatabaseService()

  // Akka Streams flow for processing user requests with backpressure
  val userProcessingFlow: Flow[(String, String), UserWithTimeStamp, akka.NotUsed] = {
    Flow[(String, String)]
      .mapAsync(parallelism = 4) { case (name, email) => // Limit concurrent database operations
        log.info(s"Processing user creation request: $name")
        dbService.createUser(name, email)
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
      
      val userFuture = dbService.getUserById(userId)
      
      onComplete(userFuture) {
        case Success(Some(user)) => 
          complete(s"User: ${user.name} (${user.email}) - Created: ${user.createdAt}")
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
      
      val usersFuture = dbService.getAllUsers()
      
      onComplete(usersFuture) {
        case Success(users) =>
          val userStream = Source(users)
            .map(user => s"User: ${user.name} (${user.email}) - Created: ${user.createdAt}")
            .intersperse("[\n  ", ",\n  ", "\n]")
            .map(ByteString(_))
          
          complete(HttpEntity(ContentTypes.`application/json`, userStream))
        case Failure(ex) =>
          log.error(ex, "Error retrieving users")
          complete(StatusCodes.InternalServerError, "Database error")
      }
    }
  }

  // Route for streaming users with pagination
  val streamUsersRoute = path("users" / "stream") {
    get {
      parameters("limit".as[Int].?(100), "offset".as[Int].?(0)) { (limit, offset) =>
        log.info(s"Received streaming request for users (limit: $limit, offset: $offset)")
        
        val userStream = dbService.streamUsers(limit, offset)
          .map(user => s"User: ${user.name} (${user.email}) - Created: ${user.createdAt}")
          .intersperse("[\n  ", ",\n  ", "\n]")
          .map(ByteString(_))
        
        complete(HttpEntity(ContentTypes.`application/json`, userStream))
      }
    }
  }

  // Route for searching users with streaming
  val searchUsersRoute = path("users" / "search") {
    get {
      parameter("q") { searchTerm =>
        log.info(s"Received search request for: $searchTerm")
        
        val userStream = dbService.searchUsers(searchTerm)
          .map(user => s"User: ${user.name} (${user.email}) - Created: ${user.createdAt}")
          .intersperse("[\n  ", ",\n  ", "\n]")
          .map(ByteString(_))
        
        complete(HttpEntity(ContentTypes.`application/json`, userStream))
      }
    }
  }

  // Route for creating a single user
  val createUserRoute = path("users") {
    post {
      formFields("name", "email") { (name, email) =>
        log.info(s"Received user creation request: $name")
        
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
        val requests = names.zip(emails)
        
        log.info(s"Received batch user creation request for ${requests.size} users")
        
        val userStream = Source(requests)
          .via(userProcessingFlow)
          .map(user => s"Created: ${user.name} (ID: ${user.id})")
          .intersperse("[\n  ", ",\n  ", "\n]")
          .map(ByteString(_))
        
        complete(HttpEntity(ContentTypes.`application/json`, userStream))
      }
    }
  }

  // Route demonstrating backpressure with slow consumer
  val backpressureDemoRoute = path("users" / "backpressure-demo") {
    get {
      log.info("Demonstrating backpressure with slow consumer")
      
      // Create a stream that produces data faster than it can be consumed
      val fastProducer = Source(1 to 1000)
        .map(i => s"User $i")
        .mapAsync(parallelism = 10) { name =>
          // Simulate fast database operations
          log.info(s"Processing user $name, time: ${System.currentTimeMillis()}")
          simulateDbLatency(name, Random.nextInt(1000))
        }
      
      // Slow consumer that processes one item at a time
      val slowConsumer = Flow[String]
        .mapAsync(parallelism = 3) { name =>
          // Simulate slow processing
          simulateDbLatency(s"Processed: $name", 1000)
        }
      
      val backpressureStream = fastProducer
        .via(slowConsumer)
        .buffer(10, akka.stream.OverflowStrategy.backpressure) // Backpressure buffer
        .map(name => s"$name\n")
        .map(ByteString(_))
      
      complete(HttpEntity(ContentTypes.`text/plain(UTF-8)`, backpressureStream))
    }
  }

  // Helper function for simulating database latency
  private def simulateDbLatency[T](result: T, delayMs: Int = 50): Future[T] = {
    Future {
      Thread.sleep(delayMs)
      result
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
    streamUsersRoute ~
    searchUsersRoute ~
    createUserRoute ~
    createUsersBatchRoute ~
    backpressureDemoRoute ~
    healthRoute

  // Start the server
  val bindingFuture = Http().newServerAt("localhost", 8081).bind(allRoutes)
  
  bindingFuture.onComplete {
    case Success(binding) =>
      log.info(s"Database Example Server online at http://localhost:8081")
      log.info("Available endpoints:")
      log.info("  GET  /health - Health check")
      log.info("  GET  /users/{id} - Get user by ID")
      log.info("  GET  /users - Get all users")
      log.info("  GET  /users/stream?limit=10&offset=0 - Stream users with pagination")
      log.info("  GET  /users/search?q=john - Search users")
      log.info("  GET  /users/backpressure-demo - Backpressure demonstration")
      log.info("  POST /users - Create single user (form: name, email)")
      log.info("  POST /users/batch - Create users in batch (form: names, emails)")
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

