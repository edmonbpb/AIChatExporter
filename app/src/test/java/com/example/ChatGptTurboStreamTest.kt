package com.example

import com.example.data.model.MessageRole
import com.example.domain.parser.ChatGptStreamDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatGptTurboStreamTest {

    private val chainFlat = """
        [{
          "title": "Chain order test",
          "default_model_slug": "gpt-5",
          "loaderData": {
            "routes/share.abc123": {
              "serverResponse": {
                "data": {
                  "title": "Chain order test",
                  "default_model_slug": "gpt-5",
                  "current_node": "n4",
                  "mapping": {
                    "n1": {
                      "id": "n1", "parent": null,
                      "message": {
                        "author": {"role": "user"}, "create_time": 40.0,
                        "content": {"content_type": "text", "parts": ["first question"]},
                        "metadata": {}
                      }
                    },
                    "n2": {
                      "id": "n2", "parent": "n1",
                      "message": {
                        "author": {"role": "assistant"}, "create_time": 30.0,
                        "content": {"content_type": "text", "parts": ["first answer"]},
                        "metadata": {}
                      }
                    },
                    "n3": {
                      "id": "n3", "parent": "n2",
                      "message": {
                        "author": {"role": "user"}, "create_time": 20.0,
                        "content": {"content_type": "text", "parts": ["second question"]},
                        "metadata": {}
                      }
                    },
                    "n4": {
                      "id": "n4", "parent": "n3",
                      "message": {
                        "author": {"role": "assistant"}, "create_time": 10.0,
                        "content": {"content_type": "text", "parts": ["second answer"]},
                        "metadata": {}
                      }
                    }
                  }
                }
              }
            }
          }
        }]
    """

    private val branchFlat = """
        [{
          "title": "Branch test",
          "current_node": "b2",
          "mapping": {
            "r": {
              "id": "r", "parent": null,
              "message": {
                "author": {"role": "user"}, "create_time": 1.0,
                "content": {"content_type": "text", "parts": ["root question"]},
                "metadata": {}
              }
            },
            "a": {
              "id": "a", "parent": "r",
              "message": {
                "author": {"role": "assistant"}, "create_time": 0.5,
                "content": {"content_type": "text", "parts": ["side branch answer"]},
                "metadata": {}
              }
            },
            "b": {
              "id": "b", "parent": "r",
              "message": {
                "author": {"role": "assistant"}, "create_time": 5.0,
                "content": {"content_type": "text", "parts": ["chosen branch answer"]},
                "metadata": {}
              }
            },
            "b2": {
              "id": "b2", "parent": "b",
              "message": {
                "author": {"role": "user"}, "create_time": 6.0,
                "content": {"content_type": "text", "parts": ["chosen follow-up"]},
                "metadata": {}
              }
            }
          }
        }]
    """

    private val noCurrentNodeFlat = """
        [{
          "title": "Create time fallback",
          "mapping": {
            "m2": {
              "id": "m2", "parent": "m1",
              "message": {
                "author": {"role": "assistant"}, "create_time": 2.0,
                "content": {"content_type": "text", "parts": ["second by time"]},
                "metadata": {}
              }
            },
            "m3": {
              "id": "m3", "parent": "m2",
              "message": {
                "author": {"role": "user"}, "create_time": 3.0,
                "content": {"content_type": "text", "parts": ["third by time"]},
                "metadata": {}
              }
            },
            "m1": {
              "id": "m1", "parent": null,
              "message": {
                "author": {"role": "user"}, "create_time": 1.0,
                "content": {"content_type": "text", "parts": ["first by time"]},
                "metadata": {}
              }
            }
          }
        }]
    """

    private val tagsFlat = """
        [{
          "title": "Tag test",
          "current_node": "t2",
          "mapping": {
            "t1": {
              "id": "t1", "parent": null,
              "message": {
                "author": {"role": "user"}, "create_time": 1.0,
                "content": {"content_type": "text", "parts": ["question with tags"]},
                "metadata": {
                  "tags": [
                    {"D": "2026-01-02T03:04:05Z"},
                    {"U": "https://example.com/a"},
                    {"B": "12345678901234567890"},
                    {"R": ["ab+", "gi"]},
                    {"S": [1, 2]},
                    {"M": ["k", {"_3": 4}]},
                    {"Y": "x"},
                    {"P": 0},
                    {"E": "boom"},
                    {"Z": 0},
                    -1
                  ]
                }
              }
            },
            "t2": {
              "id": "t2", "parent": "t1",
              "message": {
                "author": {"role": "assistant"}, "create_time": 2.0,
                "content": {"content_type": "text", "parts": ["answer with tags"]},
                "metadata": {}
              }
            }
          }
        }]
    """

    @Test
    fun loaderDataMappingFollowsParentChainFromCurrentNodeDespiteCreateTimeOrder() {
        val viaTurbo = ChatGptStreamDecoder.decodeTurboStream(chainFlat)
        val viaFlat = ChatGptStreamDecoder.decodeFlatArray(chainFlat)
        val payload = requireNotNull(viaTurbo) { "turbo stream did not decode" }

        assertEquals(viaFlat, payload)
        assertEquals("Chain order test", payload.title)
        assertEquals("gpt-5", payload.modelSlug)
        assertEquals("gpt-5", payload.modelName)
        assertEquals(
            listOf(
                MessageRole.USER to "first question",
                MessageRole.ASSISTANT to "first answer",
                MessageRole.USER to "second question",
                MessageRole.ASSISTANT to "second answer"
            ),
            payload.turns.map { it.role to it.content }
        )
    }

    @Test
    fun branchOffCurrentNodeChainIsNotRead() {
        val payload = requireNotNull(ChatGptStreamDecoder.decodeTurboStream(branchFlat)) { "branch fixture decoded to null" }

        assertEquals(
            listOf(
                MessageRole.USER to "root question",
                MessageRole.ASSISTANT to "chosen branch answer",
                MessageRole.USER to "chosen follow-up"
            ),
            payload.turns.map { it.role to it.content }
        )
    }

    @Test
    fun mappingWithoutCurrentNodeFallsBackToCreateTimeOrder() {
        val payload = requireNotNull(ChatGptStreamDecoder.decodeTurboStream(noCurrentNodeFlat)) { "fallback fixture decoded to null" }

        assertEquals(
            listOf(
                MessageRole.USER to "first by time",
                MessageRole.ASSISTANT to "second by time",
                MessageRole.USER to "third by time"
            ),
            payload.turns.map { it.role to it.content }
        )
    }

    @Test
    fun turboTagsAndSentinelsDecodeWithoutThrowingAndKeepBothTurns() {
        val payload = requireNotNull(ChatGptStreamDecoder.decodeTurboStream(tagsFlat)) { "tag fixture decoded to null" }

        assertEquals(
            listOf(
                MessageRole.USER to "question with tags",
                MessageRole.ASSISTANT to "answer with tags"
            ),
            payload.turns.map { it.role to it.content }
        )
    }

    @Test
    fun malformedJsonAndUnknownTagReturnNullWithoutThrowing() {
        assertNull(ChatGptStreamDecoder.decodeTurboStream("{bad json"))
        assertNull(ChatGptStreamDecoder.decodeTurboStream("["))
        assertNull(ChatGptStreamDecoder.decodeTurboStream("""[{"Q":1}]"""))
        assertNull(ChatGptStreamDecoder.decodeFlatArray("{bad json"))
    }
}
