# Akka HTTP with Database Calls and Akka Streams

This project demonstrates how to build a non-blocking HTTP server using Akka HTTP with database operations that leverage Akka Streams for backpressure control and efficient resource utilization.

## Key Concepts

### 1. Non-Blocking Database Operations
- All database operations return `Future[T]` instead of blocking
- Uses `onComplete` to handle asynchronous results
- Prevents thread blocking during I/O operations

### 2. Akka Streams for Backpressure
- **Source**: Produces data (e.g., database query results)
- **Flow**: Transforms data with backpressure control
- **Sink**: Consumes data at its own pace
- **Backpressure**: Automatically slows down producers when consumers can't keep up

### 3. Concurrency Control
- `mapAsync(parallelism = N)`: Limits concurrent database operations
- `buffer(size, strategy)`: Provides backpressure buffering
- Prevents overwhelming the database with too many concurrent requests

## Examples

### Basic HTTP Server (`HttpServer.scala`)
A simple example showing:
- Basic Akka HTTP routes
- Simulated database operations with `Future`
- Akka Streams for batch processing
- Backpressure control with buffers

### Database Example (`DatabaseExample.scala`)
A more comprehensive example demonstrating:
- Streaming database results with pagination
- Search operations with streaming
- Batch operations with backpressure
- Backpressure demonstration with fast producer/slow consumer

## Running the Examples

### Prerequisites
- Scala 2.13.16
- SBT

### Start the Basic Server
```bash
sbt "runMain com.akarsh.HttpServer"
```
Server runs on `http://localhost:8080`

### Start the Database Example Server
```bash
sbt "runMain com.akarsh.DatabaseExample"
```
Server runs on `http://localhost:8081`

## API Endpoints

### Basic Server (Port 8080)
- `GET /health` - Health check
- `GET /users/{id}` - Get user by ID
- `GET /users` - Get all users
- `POST /users` - Create single user (form: name, email)
- `POST /users/batch` - Create users in batch (form: names, emails)
- `POST /users/stream` - Create users with streaming (form: names, emails)

### Database Example Server (Port 8081)
- `GET /health` - Health check
- `GET /users/{id}` - Get user by ID
- `GET /users` - Get all users
- `GET /users/stream?limit=10&offset=0` - Stream users with pagination
- `GET /users/search?q=john` - Search users
- `GET /users/backpressure-demo` - Backpressure demonstration
- `POST /users` - Create single user (form: name, email)
- `POST /users/batch` - Create users in batch (form: names, emails)

## Testing the Examples

### Create a Single User
```bash
curl -X POST http://localhost:8080/users \
  -d "name=Alice&email=alice@example.com"
```

### Create Users in Batch
```bash
curl -X POST http://localhost:8080/users/batch \
  -d "names=Bob,Charlie,Diana&emails=bob@example.com,charlie@example.com,diana@example.com"
```

### Get All Users
```bash
curl http://localhost:8080/users
```

### Test Backpressure
```bash
curl http://localhost:8081/users/backpressure-demo
```

## Key Akka Streams Patterns

### 1. Basic Stream Processing
```scala
val userStream = Source(users)
  .map(user => transformUser(user))
  .map(ByteString(_))
```

### 2. Async Processing with Concurrency Control
```scala
val processingFlow = Flow[Request]
  .mapAsync(parallelism = 4) { request =>
    databaseOperation(request)
  }
```

### 3. Backpressure Buffer
```scala
val streamWithBackpressure = Source(data)
  .buffer(10, OverflowStrategy.backpressure)
  .via(processingFlow)
```

### 4. Streaming Database Results
```scala
val userStream = dbService.streamUsers(limit, offset)
  .map(user => formatUser(user))
  .intersperse("[", ",", "]")
  .map(ByteString(_))
```

## Benefits of This Approach

### 1. **Non-Blocking Operations**
- Database calls don't block HTTP threads
- Better resource utilization
- Higher throughput

### 2. **Automatic Backpressure**
- Producers automatically slow down when consumers can't keep up
- Prevents memory overflow
- Maintains system stability

### 3. **Concurrency Control**
- Limit concurrent database operations
- Prevent database overload
- Configurable parallelism

### 4. **Memory Efficiency**
- Stream large datasets without loading everything into memory
- Pagination support for large result sets
- Chunked HTTP responses

### 5. **Error Handling**
- Graceful error handling with `onComplete`
- Proper HTTP status codes
- Detailed error logging

## Real-World Database Integration

To integrate with a real database using Slick:

```scala
// Database configuration in application.conf
database {
  profile = "slick.jdbc.PostgresProfile$"
  db {
    url = "jdbc:postgresql://localhost:5432/mydb"
    user = "username"
    password = "password"
    driver = org.postgresql.Driver
  }
}

// Slick table definition
class Users(tag: Tag) extends Table[User](tag, "users") {
  def id = column[Int]("id", O.PrimaryKey, O.AutoInc)
  def name = column[String]("name")
  def email = column[String]("email")
  def * = (id, name, email) <> (User.tupled, User.unapply)
}

// Streaming database operations
def streamUsers(limit: Int, offset: Int): Source[User, NotUsed] = {
  val query = users.drop(offset).take(limit)
  Source.fromPublisher(db.stream(query.result))
}
```

## Best Practices

1. **Always use `Future` for database operations**
2. **Limit concurrency with `mapAsync(parallelism)`**
3. **Use backpressure buffers for large datasets**
4. **Handle errors gracefully with `onComplete`**
5. **Use streaming for large result sets**
6. **Implement proper logging for debugging**
7. **Use transactions for batch operations**
8. **Configure appropriate timeouts**

## Dependencies

The project uses:
- **Akka HTTP**: HTTP server framework
- **Akka Streams**: Stream processing with backpressure
- **Akka Actor**: Actor system foundation
- **Slick**: Database access layer (for real database integration)
- **Logback**: Logging framework

This architecture provides a robust foundation for building high-performance, scalable web services that can handle large datasets and high concurrency while maintaining system stability through automatic backpressure control.
