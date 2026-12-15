package fr.maif.izanami.utils

import com.github.tomakehurst.wiremock.common.FileSource
import com.github.tomakehurst.wiremock.extension.Parameters
import com.github.tomakehurst.wiremock.extension.ResponseDefinitionTransformer
import com.github.tomakehurst.wiremock.http.HttpHeaders
import com.github.tomakehurst.wiremock.http.Request
import com.github.tomakehurst.wiremock.http.ResponseDefinition

import scala.collection.mutable.ArrayBuffer

class WiremockResponseDefinitionTransformer
    extends ResponseDefinitionTransformer {
  private val capturedRequests: ArrayBuffer[(Request, HttpHeaders)] =
    ArrayBuffer()

  def requests: Seq[(Request, HttpHeaders)] = capturedRequests.synchronized {
    capturedRequests.toVector
  }

  override def transform(
      request: Request,
      responseDefinition: ResponseDefinition,
      files: FileSource,
      parameters: Parameters
  ): ResponseDefinition = {
    capturedRequests.synchronized {
      capturedRequests.addOne((request, request.getHeaders))
    }
    responseDefinition
  }

  override def getName: String = "WiremockResponseDefinitionTransformer"

  def reset(): Unit = capturedRequests.synchronized {
    capturedRequests.clear()
  }
}
