package com.akarsh
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future
import scala.math.random
import scala.concurrent.Promise
import scala.util.Try
import scala.util.Success
import scala.util.Failure


object FuturesTest extends App {
    def getValue(): Future[Int] = Future {
        Thread.sleep(100)
        42
    }


    val promise = Promise[Double]()
    val future: Future[Double] = promise.future

    def getValueFormPromise() = Future {
        Thread.sleep(100)
        val r = random()
        promise.complete(Try(r))
        for {
            i <- 1 to 10
        } {
            Thread.sleep(1)
            println(s"Thread-Name: ${Thread.currentThread().getName()}, i: $i")
        }
    }

    getValue().map(_ * 10).foreach(x => println(s"${Thread.currentThread().getName()}, value: ${x}"))
    getValueFormPromise()
    future.onComplete {
        case Success(value) => {
            Thread.sleep(3)
            println(s"Thread-Name: ${Thread.currentThread().getName()}, value: $value")
        }
        case Failure(ex) =>  println(s"Error: ${ex.getMessage()}")
    }

    println(s"${Thread.currentThread().getName()}, Hello World!!!")
}
