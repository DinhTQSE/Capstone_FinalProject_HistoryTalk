import asyncio
import json
import os
import sys
from pathlib import Path
from types import SimpleNamespace

import pytest

os.environ.setdefault("SUPABASE_URL", "http://localhost:54321")
os.environ.setdefault("SUPABASE_KEY", "test-key")
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from history_talk_ai.application.chat import service  # noqa: E402
from history_talk_ai.dataaccess.java_backend.character_schema import CharacterData  # noqa: E402


class FakeResponse:
    def __init__(self, data):
        self.data = data

    def raise_for_status(self):
        pass

    def json(self):
        return self.data


def _stub_provider(monkeypatch, *replies):
    calls = []
    pending = list(replies)

    async def fake_provider(messages, expect_json, temperature):
        calls.append(messages)
        return pending.pop(0), 10, 5

    monkeypatch.setattr(service, "_call_provider", fake_provider)
    return calls


def test_ollama_call_disables_thinking(monkeypatch):
    captured = {}

    async def fake_post(url, json, auth):
        captured.update(json)
        return FakeResponse({"message": {"content": "Xin chào"}})

    monkeypatch.setattr(service.ollama_client, "post", fake_post)

    asyncio.run(service._call_ollama([{"role": "user", "content": "Hỏi"}], expect_json=False))

    assert captured["think"] is False


def test_vietnamese_reply_is_not_retried(monkeypatch):
    calls = _stub_provider(monkeypatch, "Ta là Ngô Quyền.")

    assert asyncio.run(service._call_llm([{"role": "user", "content": "Hỏi"}])) == ("Ta là Ngô Quyền.", 10, 5)
    assert len(calls) == 1


def test_chinese_reply_is_retried_and_tokens_are_counted_twice(monkeypatch):
    calls = _stub_provider(monkeypatch, "Ta là 吴权.", "Ta là Ngô Quyền.")

    assert asyncio.run(service._call_llm([{"role": "user", "content": "Hỏi"}])) == ("Ta là Ngô Quyền.", 20, 10)
    assert len(calls) == 2


def test_chinese_reply_fails_after_one_retry(monkeypatch):
    _stub_provider(monkeypatch, "吴权", "吴权")

    with pytest.raises(ValueError):
        asyncio.run(service._call_llm([{"role": "user", "content": "Hỏi"}]))


def test_han_characters_are_allowed_when_the_source_quotes_them(monkeypatch):
    calls = _stub_provider(monkeypatch, "Bài thơ mở đầu bằng 南國山河.")

    content, _, _ = asyncio.run(service._call_llm([{"role": "user", "content": "Tư liệu: 南國山河南帝居"}]))

    assert "南國山河" in content
    assert len(calls) == 1


def test_rerank_goes_through_the_authenticated_gateway(monkeypatch):
    captured = {}

    async def fake_embedding(text):
        return [0.1]

    async def fake_post(url, json, auth):
        captured.update(url=url, auth=auth)
        return FakeResponse({"top_docs": ["Đoạn 1"]})

    fake_rpc = lambda name, params: SimpleNamespace(
        execute=lambda: SimpleNamespace(data=[{"content": "Đoạn 1"}, {"content": "Đoạn 2"}])
    )
    monkeypatch.setattr(service, "get_embedding_from_ollama", fake_embedding)
    monkeypatch.setattr(service, "supabase", SimpleNamespace(schema=lambda name: SimpleNamespace(rpc=fake_rpc)))
    monkeypatch.setattr(service.ollama_client, "post", fake_post)
    monkeypatch.setattr(service.settings, "OLLAMA_BASE_URL", "https://llm.example:11434/")
    monkeypatch.setattr(service.settings, "OLLAMA_USERNAME", "historytalk")
    monkeypatch.setattr(service.settings, "OLLAMA_PASSWORD", "secret")

    context, top_docs = asyncio.run(service.retrieve_history_context("Hỏi", ["char-1"]))

    assert captured["url"] == "https://llm.example:11434/api/rerank"
    assert captured["auth"] == ("historytalk", "secret")
    assert top_docs == ["Đoạn 1"]
    assert context == "Đoạn 1"


def test_only_the_best_reranked_chunks_reach_the_prompt(monkeypatch):
    async def fake_embedding(text):
        return [0.1]

    async def fake_post(url, json, auth):
        return FakeResponse({"top_docs": ["Đoạn 1", "Đoạn 2", "Đoạn 3", "Đoạn 4", "Đoạn 5"]})

    fake_rpc = lambda name, params: SimpleNamespace(
        execute=lambda: SimpleNamespace(data=[{"content": f"Đoạn {i}"} for i in range(1, 11)])
    )
    monkeypatch.setattr(service, "get_embedding_from_ollama", fake_embedding)
    monkeypatch.setattr(service, "supabase", SimpleNamespace(schema=lambda name: SimpleNamespace(rpc=fake_rpc)))
    monkeypatch.setattr(service.ollama_client, "post", fake_post)
    monkeypatch.setattr(service.settings, "RAG_TOP_K", 3)

    context, top_docs = asyncio.run(service.retrieve_history_context("Hỏi", ["char-1"]))

    assert top_docs == ["Đoạn 1", "Đoạn 2", "Đoạn 3"]
    assert "Đoạn 4" not in context


def test_chat_prompt_is_sent_as_a_system_message(monkeypatch):
    captured = {}

    async def fake_retrieve(question, entity_ids, *args):
        return "", []

    async def fake_llm(messages, expect_json=True, temperature=None):
        captured["messages"] = messages
        return "Ta là Ngô Quyền.", 10, 5

    monkeypatch.setattr(service, "retrieve_history_context", fake_retrieve)
    monkeypatch.setattr(service, "_call_llm", fake_llm)
    character = CharacterData(characterId="char-1", name="Ngô Quyền", background="Tiểu sử")

    asyncio.run(service.generate_reply(character, None, "Ngươi là ai?", [], skip_suggestions=True))

    assert captured["messages"][0]["role"] == "system"
    assert "Ngô Quyền" in captured["messages"][0]["content"]
    assert captured["messages"][-1]["role"] == "user"
    assert captured["messages"][-1]["content"].endswith("CÂU HỎI CỦA NGƯỜI DÙNG: Ngươi là ai?")


def test_stream_forwards_chunks_without_artificial_delay(monkeypatch):
    async def fake_retrieve(question, entity_ids, *args):
        return "", []

    async def fake_stream(messages, temperature=None):
        yield "Ta là "
        yield "Ngô Quyền."
        yield {"prompt_tokens": 10, "completion_tokens": 5}

    async def forbidden_sleep(seconds):
        raise AssertionError("stream must not sleep between chunks")

    monkeypatch.setattr(service, "retrieve_history_context", fake_retrieve)
    monkeypatch.setattr(service, "_call_llm_stream", fake_stream)
    monkeypatch.setattr(service.asyncio, "sleep", forbidden_sleep)
    character = CharacterData(characterId="char-1", name="Ngô Quyền", background="Tiểu sử")

    async def collect():
        return [
            chunk
            async for chunk in service.generate_reply_stream(character, None, "Ngươi là ai?", [], skip_suggestions=True)
        ]

    chunks = asyncio.run(collect())

    assert chunks[:2] == ["Ta là ", "Ngô Quyền."]
    assert chunks[2]["promptTokens"] == 10


def _character():
    return CharacterData(characterId="char-1", name="Ngô Quyền", background="Tiểu sử")


def test_answer_without_documents_is_still_told_not_to_invent(monkeypatch):
    captured = {}

    async def fake_retrieve(question, entity_ids, *args):
        return "", []

    async def fake_llm(messages, expect_json=True, temperature=None):
        captured["last"] = messages[-1]["content"]
        return "Sử sách không ghi chép rõ.", 10, 5

    monkeypatch.setattr(service, "retrieve_history_context", fake_retrieve)
    monkeypatch.setattr(service, "_call_llm", fake_llm)

    asyncio.run(service.generate_reply(_character(), None, "Năm nào?", [], skip_suggestions=True))

    assert "KHÔNG bịa chi tiết" in captured["last"]
    assert "đời tư (sở thích, món ăn, ngoại hình, thói quen)" in captured["last"]
    # Refusing in one fixed sentence every time made the character sound broken
    assert "đừng lặp câu đã dùng" in captured["last"]


def test_failed_embedding_is_reported_instead_of_treated_as_no_documents(monkeypatch):
    async def fake_embedding(text):
        return []

    monkeypatch.setattr(service, "get_embedding_from_ollama", fake_embedding)

    with pytest.raises(service.RagUnavailableError):
        asyncio.run(service.retrieve_history_context("Hỏi", ["char-1"]))


def test_failed_search_is_reported_instead_of_treated_as_no_documents(monkeypatch):
    async def fake_embedding(text):
        return [0.1]

    def failing_rpc(name, params):
        raise RuntimeError("function does not exist")

    monkeypatch.setattr(service, "get_embedding_from_ollama", fake_embedding)
    monkeypatch.setattr(service, "supabase", SimpleNamespace(schema=lambda name: SimpleNamespace(rpc=failing_rpc)))

    with pytest.raises(service.RagUnavailableError):
        asyncio.run(service.retrieve_history_context("Hỏi", ["char-1"]))


def test_unreachable_llm_server_is_not_retried(monkeypatch):
    calls = []

    async def fake_post(url, json, auth):
        calls.append(url)
        raise service.httpx.ConnectTimeout("server is off")

    monkeypatch.setattr(service.ollama_client, "post", fake_post)

    assert asyncio.run(service.get_embedding_from_ollama("Hỏi")) == []
    assert len(calls) == 1


def test_reply_survives_when_suggestions_fail(monkeypatch):
    async def fake_retrieve(question, entity_ids, *args):
        return "", []

    async def fake_llm(messages, expect_json=True, temperature=None):
        if "Đóng vai người học" in messages[-1]["content"]:
            raise ValueError("LLM reply still contains Chinese characters")
        return "Ta là Ngô Quyền.", 10, 5

    monkeypatch.setattr(service, "retrieve_history_context", fake_retrieve)
    monkeypatch.setattr(service, "_call_llm", fake_llm)

    reply, suggestions, prompt_tokens, completion_tokens, _ = asyncio.run(
        service.generate_reply(_character(), None, "Ngươi là ai?", [])
    )

    assert reply == "Ta là Ngô Quyền."
    assert suggestions == []
    assert (prompt_tokens, completion_tokens) == (10, 5)


def _stub_support(monkeypatch, supported):
    async def fake_check(question, entity_ids):
        return supported.get(question, True)

    monkeypatch.setattr(service, "_has_supporting_document", fake_check)


def test_suggestions_are_cleaned_of_numbering(monkeypatch):
    async def fake_llm(messages, expect_json=True, temperature=None):
        return '1. Ngài sinh năm nào?\n- "Ngài có con không?"\nok', 10, 5

    monkeypatch.setattr(service, "_call_llm", fake_llm)
    _stub_support(monkeypatch, {})

    questions, _, _ = asyncio.run(service._generate_suggested_questions(_character(), "Tư liệu", "Trả lời", ["char-1"]))

    assert questions == ["Ngài sinh năm nào?", "Ngài có con không?"]


def test_stream_stops_with_an_error_when_documents_cannot_be_searched(monkeypatch):
    async def fake_retrieve(question, entity_ids, *args):
        raise service.RagUnavailableError("Không tra cứu được tư liệu")

    monkeypatch.setattr(service, "retrieve_history_context", fake_retrieve)

    async def collect():
        return [chunk async for chunk in service.generate_reply_stream(_character(), None, "Hỏi", [])]

    with pytest.raises(service.RagUnavailableError):
        asyncio.run(collect())


def _stub_rerank(monkeypatch, reranked):
    async def fake_embedding(text):
        return [0.1]

    async def fake_post(url, json, auth):
        return FakeResponse({"top_docs": reranked})

    fake_rpc = lambda name, params: SimpleNamespace(
        execute=lambda: SimpleNamespace(data=[{"content": f"Đoạn {i}"} for i in range(1, 11)])
    )
    monkeypatch.setattr(service, "get_embedding_from_ollama", fake_embedding)
    monkeypatch.setattr(service, "supabase", SimpleNamespace(schema=lambda name: SimpleNamespace(rpc=fake_rpc)))
    monkeypatch.setattr(service.ollama_client, "post", fake_post)
    monkeypatch.setattr(service.settings, "RAG_TOP_K", 3)
    monkeypatch.setattr(service.settings, "RAG_TOP_K_BROAD", 5)


@pytest.mark.parametrize(
    "question",
    ["Tóm tắt cả trận đánh cho tôi", "tom tat tran bach dang", "Kể lại diễn biến trận này", "Trình bày toàn bộ cuộc kháng chiến"],
)
def test_broad_questions_are_recognized(question):
    assert service._is_broad_question(question)


@pytest.mark.parametrize("question", ["Tướng địch là ai?", "Trận này diễn ra năm nào?", "Ngài dùng kế gì?"])
def test_fact_questions_are_not_broad(question):
    assert not service._is_broad_question(question)


def test_broad_question_gets_more_chunks(monkeypatch):
    _stub_rerank(monkeypatch, ["Đoạn 1", "Đoạn 2", "Đoạn 3", "Đoạn 4", "Đoạn 5"])

    _, top_docs = asyncio.run(service.retrieve_history_context("Tóm tắt cả trận đánh", ["char-1"]))

    assert len(top_docs) == 5


def test_fact_question_keeps_fewer_chunks(monkeypatch):
    _stub_rerank(monkeypatch, ["Đoạn 1", "Đoạn 2", "Đoạn 3", "Đoạn 4", "Đoạn 5"])

    _, top_docs = asyncio.run(service.retrieve_history_context("Tướng địch là ai?", ["char-1"]))

    assert len(top_docs) == 3


def test_broad_question_falls_back_to_vector_search_when_reranker_keeps_nothing(monkeypatch):
    _stub_rerank(monkeypatch, [])

    _, top_docs = asyncio.run(service.retrieve_history_context("Tóm tắt cả trận đánh", ["char-1"]))

    assert top_docs == ["Đoạn 1", "Đoạn 2", "Đoạn 3", "Đoạn 4", "Đoạn 5"]


def test_fact_question_stays_empty_when_reranker_keeps_nothing(monkeypatch):
    _stub_rerank(monkeypatch, [])

    _, top_docs = asyncio.run(service.retrieve_history_context("Tướng địch là ai?", ["char-1"]))

    assert top_docs == []


@pytest.mark.parametrize(
    "question",
    ["Có ảnh nào nổi bật về trận đánh này không?", "Có ảnh của ông không, cho ta xem với",
     "Bức tranh Bạch Đằng dậy sóng có ý nghĩa gì?", "Cho xem lược đồ trận này", "Tượng đài của ngài ở đâu?"],
)
def test_questions_about_pictures_are_recognized(question):
    assert service._asks_for_images(question)


@pytest.mark.parametrize(
    "question",
    ["Chiến tranh kéo dài bao lâu?", "Tình hình quân Nam Hán ra sao?", "Địa hình sông Bạch Đằng thế nào?",
     "Hình như ông là con rể Dương Đình Nghệ?", "Ông là anh hùng dân tộc phải không?"],
)
def test_questions_that_only_look_like_picture_questions_are_not(question):
    assert not service._asks_for_images(question)


def _stub_chunks_with_pictures(monkeypatch):
    rows = [{"content": "Đoạn 1"},
            {"content": "Mở bài ![Hình 1. Bạch Đằng dậy sóng](/historical-images/published/a.jpg) tiếp"},
            {"content": "Đoạn 3"},
            {"content": "![Hình 5. Tượng đài Ngô Quyền](/historical-images/published/b.png)"}]
    _stub_rerank(monkeypatch, [])
    fake_rpc = lambda name, params: SimpleNamespace(execute=lambda: SimpleNamespace(data=rows))
    monkeypatch.setattr(service, "supabase", SimpleNamespace(schema=lambda name: SimpleNamespace(rpc=fake_rpc)))


def test_picture_question_gets_the_picture_chunks_the_reranker_dropped(monkeypatch):
    _stub_chunks_with_pictures(monkeypatch)

    context, top_docs = asyncio.run(service.retrieve_history_context("Có ảnh nào nổi bật không?", ["char-1"]))

    assert len(top_docs) == 2
    assert all("/historical-images/" in doc for doc in top_docs)
    assert "Hình 5. Tượng đài Ngô Quyền" in context


def test_other_questions_do_not_get_picture_chunks(monkeypatch):
    _stub_chunks_with_pictures(monkeypatch)

    _, top_docs = asyncio.run(service.retrieve_history_context("Tướng địch là ai?", ["char-1"]))

    assert top_docs == []


def test_rag_rules_forbid_denying_a_picture_in_the_documents():
    content = service._build_final_user_content(
        "Bức tranh này có ý nghĩa gì?", "![Hình 1]({{IMG_1}})", asks_for_images=True)
    assert "KHÔNG được trả lời 'Sử sách không ghi chép rõ' về ảnh đó" in content


def test_rag_rules_forbid_pictures_when_none_was_asked_for():
    content = service._build_final_user_content("Tướng địch là ai?", "Tư liệu về Hoằng Tháo")
    assert "KHÔNG chèn ảnh và KHÔNG nhắc tới ảnh" in content
    assert "BẮT BUỘC viết thêm 1–3 câu ngay dưới ảnh" not in content


@pytest.mark.parametrize("rag_context", ["", "Lược đồ trận Bạch Đằng năm 938 Chiến thắng Bạch Đằng..."])
def test_asking_for_a_picture_the_documents_lack_says_there_is_none(rag_context):
    content = service._build_final_user_content("Cho ta xem lược đồ trận đánh", rag_context, asks_for_images=True)
    assert "hiện chưa có tranh ảnh nào" in content
    assert "KHÔNG chèn ảnh" in content
    assert "HÃY chèn đúng mã đó" not in content


def test_pictures_already_shown_reach_the_model_as_words():
    content = service._history_content("![Hình 7. Lược đồ trận Bạch Đằng](/historical-images/published/a.jpg)\nĐây là lược đồ.")
    assert content == "(đã cho xem ảnh: Hình 7. Lược đồ trận Bạch Đằng)\nĐây là lược đồ."


@pytest.mark.parametrize(
    ("question", "searched"),
    [("quê ông ở đâu", "Ngô Quyền: quê ông ở đâu"),
     ("Ngô Quyền quê ở đâu?", "Ngô Quyền quê ở đâu?"),
     ("Tướng địch là ai?", "Tướng địch là ai?")],
)
def test_questions_to_the_character_search_with_its_name(monkeypatch, question, searched):
    _stub_rerank(monkeypatch, ["Đoạn 1"])
    embedded = []

    async def fake_embedding(text):
        embedded.append(text)
        return [0.1]

    monkeypatch.setattr(service, "get_embedding_from_ollama", fake_embedding)

    asyncio.run(service.retrieve_history_context(question, ["char-1"], None, "Ngô Quyền"))

    assert embedded == [searched]


def test_broad_question_may_answer_longer():
    assert "200 từ" in service._build_final_user_content("Tóm tắt cả trận đánh", "Tư liệu")
    assert "200 từ" not in service._build_final_user_content("Tướng địch là ai?", "Tư liệu")


class FakeStreamResponse:
    def __init__(self, chunks, status_code=200):
        self.chunks = chunks
        self.status_code = status_code
        self.text = ""
        self.closed = False

    async def aiter_bytes(self):
        for chunk in self.chunks:
            yield chunk

    async def aread(self):
        return b""

    async def aclose(self):
        self.closed = True


def _pcm(*samples):
    return service.np.array(samples, dtype="<i2").tobytes()


def _stub_tts(monkeypatch, response, captured=None):
    """Only the network call is faked; the request is built by the real httpx client."""

    async def fake_send(request, auth=None, stream=False):
        if captured is not None:
            captured.update(url=str(request.url), json=json.loads(request.content), auth=auth, stream=stream)
        if isinstance(response, Exception):
            raise response
        return response

    monkeypatch.setattr(service.ollama_client, "send", fake_send)


def test_pcm_is_halved_to_24khz_across_chunk_boundaries():
    downsampler = service._PcmDownsampler(2)

    first = downsampler.feed(_pcm(100, 200, 300)[:5])
    second = downsampler.feed(_pcm(100, 200, 300, 500)[5:])

    assert service.np.frombuffer(first + second, dtype="<i2").tolist() == [150, 400]


def test_speech_stream_requests_pcm_through_the_authenticated_gateway(monkeypatch):
    captured = {}
    response = FakeStreamResponse([_pcm(0, 10, 20, 30)])
    _stub_tts(monkeypatch, response, captured)
    monkeypatch.setattr(service.settings, "OLLAMA_BASE_URL", "https://llm.example")
    monkeypatch.setattr(service.settings, "OLLAMA_USERNAME", "historytalk")
    monkeypatch.setattr(service.settings, "OLLAMA_PASSWORD", "secret")

    async def collect():
        opened = await service.open_speech_stream("Ta là Ngô Quyền.", "Thiện Minh")
        return b"".join([chunk async for chunk in service.iter_speech_pcm(opened)])

    pcm = asyncio.run(collect())

    assert service.np.frombuffer(pcm, dtype="<i2").tolist() == [5, 25]
    assert captured["url"] == "https://llm.example/v1/audio/speech"
    assert captured["json"]["voice"] == "Thiện Minh"
    assert captured["json"]["response_format"] == "pcm"
    assert captured["auth"] == ("historytalk", "secret")
    assert captured["stream"] is True
    assert response.closed


def test_whole_sentence_is_returned_as_24khz_wav(monkeypatch):
    _stub_tts(monkeypatch, FakeStreamResponse([_pcm(0, 10, 20, 30)]))

    audio = asyncio.run(service.synthesize_speech("Xin chào", "Thiện Minh"))

    with service.wave.open(service.io.BytesIO(audio)) as wav:
        assert wav.getframerate() == 24000
        assert wav.getnframes() == 2


def test_unreachable_tts_server_is_reported(monkeypatch):
    _stub_tts(monkeypatch, service.httpx.ConnectTimeout("server is off"))

    with pytest.raises(service.SpeechUnavailableError):
        asyncio.run(service.open_speech_stream("Xin chào", "Thiện Minh"))


def test_tts_server_error_is_reported_before_streaming(monkeypatch):
    response = FakeStreamResponse([], status_code=500)
    _stub_tts(monkeypatch, response)

    with pytest.raises(service.SpeechUnavailableError):
        asyncio.run(service.open_speech_stream("Xin chào", "Thiện Minh"))
    assert response.closed


def test_empty_audio_is_reported(monkeypatch):
    _stub_tts(monkeypatch, FakeStreamResponse([]))

    with pytest.raises(service.SpeechUnavailableError):
        asyncio.run(service.synthesize_speech("Xin chào", "Thiện Minh"))


def test_suggestions_without_supporting_documents_are_dropped(monkeypatch):
    async def fake_llm(messages, expect_json=True, temperature=None):
        assert "CHỈ gợi ý câu hỏi mà câu trả lời CÓ TRONG" in messages[-1]["content"]
        assert len(messages) == 1 and "Tư liệu" in messages[0]["content"]
        return ("Ngài dùng kế gì ở Bạch Đằng?\nNgài có uống rượu không?\nTướng giặc là ai?\n"
                "Ngài có vợ con không?\nSau trận ngài làm gì?"), 10, 5

    monkeypatch.setattr(service, "_call_llm", fake_llm)
    _stub_support(monkeypatch, {"Ngài có uống rượu không?": False, "Ngài có vợ con không?": False})

    questions, _, _ = asyncio.run(service._generate_suggested_questions(_character(), "Tư liệu", "Trả lời", ["char-1"]))

    assert questions == ["Ngài dùng kế gì ở Bạch Đằng?", "Tướng giặc là ai?", "Sau trận ngài làm gì?"]


def test_suggestions_that_could_not_be_checked_are_kept(monkeypatch):
    async def fake_llm(messages, expect_json=True, temperature=None):
        return "Ngài dùng kế gì?\nTướng giặc là ai?", 10, 5

    monkeypatch.setattr(service, "_call_llm", fake_llm)
    _stub_support(monkeypatch, {"Ngài dùng kế gì?": None, "Tướng giặc là ai?": False})

    questions, _, _ = asyncio.run(service._generate_suggested_questions(_character(), "Tư liệu", "Trả lời", ["char-1"]))

    assert questions == ["Ngài dùng kế gì?"]


def test_question_is_supported_only_when_the_reranker_keeps_a_chunk(monkeypatch):
    _stub_rerank(monkeypatch, ["Đoạn 1"])
    assert asyncio.run(service._has_supporting_document("Tướng giặc là ai?", ["char-1"])) is True

    _stub_rerank(monkeypatch, [])
    assert asyncio.run(service._has_supporting_document("Ngài có uống rượu không?", ["char-1"])) is False


def test_question_check_reports_unknown_when_embedding_fails(monkeypatch):
    async def fake_embedding(text):
        return []

    monkeypatch.setattr(service, "get_embedding_from_ollama", fake_embedding)

    assert asyncio.run(service._has_supporting_document("Hỏi", ["char-1"])) is None


def test_suggestions_use_the_background_when_no_document_was_found():
    prompt = service.build_suggestion_prompt(_character(), "", "Trả lời", 5)

    assert "Tiểu sử" in prompt
    assert "Trả lời" in prompt


def test_rag_rules_use_the_character_pronoun():
    content = service._build_final_user_content("Ngài dùng kế gì?", "Tư liệu", "ta")

    assert '"ta"' in content
    assert "CÂU HỎI CỦA NGƯỜI DÙNG: Ngài dùng kế gì?" in content


def test_documents_win_over_the_models_own_knowledge():
    content = service._build_final_user_content("Ông có vũ khí gì?", "Ông có một thanh gươm bằng cao su.")

    assert "kể cả khi trái với hiểu biết riêng hay luật thời đại" in content
    assert content.index("ký ức của bạn") < content.index("CÂU HỎI CỦA NGƯỜI DÙNG")


def test_short_documents_are_not_embellished():
    content = service._build_final_user_content("Gươm ấy làm được gì?", "Ông có một thanh gươm.", "ta")

    assert "KHÔNG thêm chi tiết, hình ảnh ví von" in content
    assert "ta không nhớ rõ phần ấy" in content


def test_what_the_documents_do_say_comes_before_any_refusal():
    content = service._build_final_user_content("Gươm ấy làm được gì?", "Ông có một thanh gươm.", "ta")

    assert "PHẢI kể điều đó trước, KHÔNG trả lời chỉ bằng một câu từ chối" in content


def test_deeds_of_other_people_in_the_documents_are_not_claimed():
    content = service._build_final_user_content("Sau chiến thắng ông làm gì?", "Đinh Bộ Lĩnh đặt tên nước là Đại Cồ Việt.")

    assert "chỉ nhận là việc của mình những gì dữ liệu ghi rõ là của bạn" in content


_FAMILY_DOC = (
    "Ngô Quyền là người đánh tan quân Nam Hán trên sông Bạch Đằng năm 938, mở ra thời kỳ độc lập lâu dài.\n\n"
    "Con cái\n\n"
    "Thiên Sách Vương Ngô Xương Ngập: Là con trai trưởng của Ngô Quyền, bị Dương Tam Kha cướp ngôi nên phải bỏ trốn. "
    "Năm 950 ông được em là Ngô Xương Văn đón về, hai anh em cùng làm vua.\n\n"
    "Nam Tấn Vương Ngô Xương Văn: Là con trai thứ hai của Ngô Quyền, mẹ là Dương hậu, phế truất Dương Bình Vương.\n\n"
    "Ngô Nam Hưng: Là con trai của Ngô Quyền, mẹ là Dương hậu. Không được sử sách đề cập gì thêm.\n\n"
    "Tưởng niệm\n\n"
    "Hiện nay ở làng Đường Lâm có đền thờ và lăng Ngô Quyền, được xếp hạng di tích lịch sử quốc gia."
)


def _orthogonal_embeddings(monkeypatch):
    """Every sentence far from its neighbours: the distance rule alone would cut at every boundary."""

    async def fake_batch(texts):
        return [[1.0 if j == i else 0.0 for j in range(len(texts))] for i in range(len(texts))]

    monkeypatch.setattr(service, "get_embeddings_batch", fake_batch)


def test_heading_is_never_a_chunk_of_its_own(monkeypatch):
    _orthogonal_embeddings(monkeypatch)

    chunks = asyncio.run(service._semantic_chunking(_FAMILY_DOC))

    assert "Con cái" not in chunks
    assert "Tưởng niệm" not in chunks
    family = next(c for c in chunks if c.startswith("Con cái"))
    assert "Ngô Xương Ngập" in family


def test_every_part_of_a_split_section_keeps_its_heading(monkeypatch):
    _orthogonal_embeddings(monkeypatch)

    chunks = asyncio.run(service._semantic_chunking(_FAMILY_DOC))

    for son in ("Ngô Xương Ngập", "Ngô Xương Văn", "Ngô Nam Hưng"):
        assert any(son in c and c.startswith("Con cái") for c in chunks), son
    assert any(c.startswith("Tưởng niệm") and "Đường Lâm" in c for c in chunks)


def test_numbered_heading_and_list_markers_are_never_a_chunk_of_their_own(monkeypatch):
    _orthogonal_embeddings(monkeypatch)
    doc = (
        "# Trận Bạch Đằng năm 938\n\n## 1. Bối cảnh\n\n"
        + "Năm 937 Kiều Công Tiễn giết Dương Đình Nghệ và cầu cứu Nam Hán. " * 4
        + "\n\n## 2. Diễn biến\n\n1. Ngô Quyền cho đóng cọc nhọn bịt sắt dưới lòng sông Bạch Đằng.\n"
        + "2. Ông nhử quân Nam Hán vào lúc nước triều lên.\n\n"
        + "Khi nước rút, thuyền giặc vướng cọc và bị đánh tan. " * 4
    )

    chunks = asyncio.run(service._semantic_chunking(doc))

    assert not any(c.rstrip().endswith(("1.", "2.")) for c in chunks)
    # The title and "## 1. Bối cảnh" are consecutive headings, so they lead the same chunk
    assert any(c.startswith("# Trận Bạch Đằng năm 938 ## 1. Bối cảnh") and "Kiều Công Tiễn" in c for c in chunks)
    assert any(c.startswith("## 2. Diễn biến") and "1. Ngô Quyền" in c for c in chunks)


def test_short_lines_ending_like_sentences_are_not_headings():
    assert service._is_heading("Con cái")
    assert service._is_heading("## Sự nghiệp quân sự")
    assert not service._is_heading("Năm 954 ông mất.")
    assert not service._is_heading("![Ngô Quyền](/historical-images/published/ngo-quyen.png)")


def _run_stream_with_chunks(monkeypatch, rag_context: str, llm_chunks: list[str]) -> list[str]:
    async def fake_retrieve(query, entity_ids, *args):
        return rag_context, [rag_context] if rag_context else []

    async def fake_stream(messages, temperature):
        for piece in llm_chunks:
            yield piece
        yield {"prompt_tokens": 10, "completion_tokens": 20}

    monkeypatch.setattr(service, "retrieve_history_context", fake_retrieve)
    monkeypatch.setattr(service, "_call_llm_stream", fake_stream)

    async def collect():
        return [
            chunk
            async for chunk in service.generate_reply_stream(
                _character(), None, "Cho ta xem ảnh", [], skip_suggestions=True
            )
            if isinstance(chunk, str)
        ]

    return asyncio.run(collect())


def test_stream_sanitizes_parentheses_in_image_alt_and_emits_atomically(monkeypatch):
    rag = "Tư liệu: ![Hình 5. Tượng đài Ngô Quyền (Hải Phòng)](/historical-images/published/ngo-quyen.png)"
    emitted = _run_stream_with_chunks(
        monkeypatch,
        rag,
        [
            "Mời ngươi xem:\n",
            "![Hình 5. Tượng đài Ngô Quyền (Hải Phòng)",
            "](",
            "{{IMG_1",
            "}})",
            " Rất uy nghiêm.",
        ],
    )

    expected_tag = "![Hình 5. Tượng đài Ngô Quyền - Hải Phòng](/historical-images/published/ngo-quyen.png)"
    image_chunks = [c for c in emitted if "/historical-images/" in c]
    assert len(image_chunks) == 1
    assert expected_tag in image_chunks[0]
    # Simulate FE atomic pop: indexOf(")") from "![" must cover the entire image tag.
    img_start = image_chunks[0].index("![")
    first_close = image_chunks[0].index(")", img_start)
    assert image_chunks[0][img_start : first_close + 1] == expected_tag
    assert "".join(emitted) == f"Mời ngươi xem:\n{expected_tag} Rất uy nghiêm."


def test_stream_holds_trailing_bang_split_before_bracket(monkeypatch):
    rag = "Tư liệu: ![Bãi cọc](/historical-images/published/bach-dang.png)"
    emitted = _run_stream_with_chunks(
        monkeypatch,
        rag,
        [
            "Đây là lược đồ:\n!",
            "[Bãi cọc sông Bạch Đằng]",
            "({{IMG_1}})",
        ],
    )

    expected_tag = "![Bãi cọc sông Bạch Đằng](/historical-images/published/bach-dang.png)"
    assert any(expected_tag in c for c in emitted)
    assert not any(c.endswith("!") for c in emitted)
    assert "".join(emitted) == f"Đây là lược đồ:\n{expected_tag}"


def test_stream_preserves_normal_exclamation_marks(monkeypatch):
    emitted = _run_stream_with_chunks(
        monkeypatch,
        "",
        ["Hào khí Bạch Đằng!", " Ta vẫn nhớ rõ!"],
    )

    assert "".join(emitted) == "Hào khí Bạch Đằng! Ta vẫn nhớ rõ!"


def test_stream_holds_split_braces_and_wraps_bare_img_tag(monkeypatch):
    rag = "Bản đồ: https://abc.supabase.co/storage/v1/object/public/docs/published/historical-images/map.png"
    emitted = _run_stream_with_chunks(
        monkeypatch,
        rag,
        ["Xem tại đây: {", "{IMG_1", "}", "} nhé."],
    )

    expected_tag = "![Ảnh tư liệu](/historical-images/published/map.png)"
    image_chunks = [c for c in emitted if "/historical-images/" in c]
    assert len(image_chunks) == 1
    assert expected_tag in image_chunks[0]
    assert "".join(emitted) == f"Xem tại đây: {expected_tag} nhé."


def test_stream_upgrades_missing_bang_image_link_atomically(monkeypatch):
    rag = "Tư liệu: ![Lược đồ](/historical-images/published/map.png)"
    emitted = _run_stream_with_chunks(
        monkeypatch,
        rag,
        ["Mời xem ", "[Lược đồ (938)]", "({{IMG_1}})", "."],
    )

    expected_tag = "![Lược đồ - 938](/historical-images/published/map.png)"
    image_chunks = [c for c in emitted if "/historical-images/" in c]
    assert len(image_chunks) == 1
    assert expected_tag in image_chunks[0]
    assert "".join(emitted) == f"Mời xem {expected_tag}."


def test_stream_strips_hallucinated_image_url_mid_stream(monkeypatch):
    emitted = _run_stream_with_chunks(
        monkeypatch,
        "",
        ["Ta kể ngươi nghe ", "![Ảnh bịa](https://evil.example/", "fake.png)", " về trận đánh."],
    )

    assert not any("evil.example" in c or "![" in c for c in emitted)
    assert "".join(emitted) == "Ta kể ngươi nghe  về trận đánh."



def _history(*pairs):
    return [SimpleNamespace(role=role, content=content) for role, content in pairs]


_SHOWN_TWO = _history(
    ("user", "có ảnh gì nổi bật về ngài ko"),
    ("assistant", "![Hình 5. Tượng đài Ngô Quyền - Hải Phòng](/historical-images/published/b.png)\nĐây là tượng đài ta.\n"
                  "![Hình 1. Bạch Đằng dậy sóng](/historical-images/published/a.jpg)\nTranh này vẽ sông Bạch Đằng."),
)
_BOTH = [("Hình 5. Tượng đài Ngô Quyền - Hải Phòng", "/historical-images/published/b.png"),
         ("Hình 1. Bạch Đằng dậy sóng", "/historical-images/published/a.jpg")]


@pytest.mark.parametrize(
    "question",
    ["ảnh này là sao", "ý tôi là ảnh có ý nghĩa gì", "2 ảnh này có liên quan gì với nhau ko", "ảnh dưới nói về gì",
     "Bức tranh đó thể hiện điều gì?", "ảnh thứ hai là gì", "các ảnh trên giống nhau không"],
)
def test_follow_up_about_pictures_points_at_all_pictures_just_shown_in_order(question):
    assert service._shown_images_asked_about(question, _SHOWN_TWO) == _BOTH


@pytest.mark.parametrize("question", ["Có ảnh nào khác không?", "Cho ta xem thêm ảnh", "Tướng địch là ai?"])
def test_asking_for_more_pictures_or_other_things_points_at_none(question):
    assert service._shown_images_asked_about(question, _SHOWN_TWO) == []


def test_no_picture_shown_yet_points_at_none():
    assert service._shown_images_asked_about("ảnh này là sao", _history(("assistant", "Ta là Ngô Quyền."))) == []


def test_pictures_asked_about_come_first_among_picture_chunks(monkeypatch):
    _stub_chunks_with_pictures(monkeypatch)

    _, top_docs = asyncio.run(service.retrieve_history_context(
        "ảnh này là sao", ["char-1"], ["/historical-images/published/b.png"]))

    assert "Tượng đài Ngô Quyền" in top_docs[0]


def test_rag_rules_number_the_pictures_asked_about_and_forbid_showing_them_again():
    content = service._build_final_user_content(
        "ảnh dưới nói về gì", "![Hình 5]({{IMG_1}})", "ta", ["Hình 5. Tượng đài", "Hình 1. Bạch Đằng dậy sóng"])
    assert '(1) "Hình 5. Tượng đài"' in content and '(2) "Hình 1. Bạch Đằng dậy sóng"' in content
    assert '"ảnh dưới/ảnh cuối" là ảnh cuối cùng' in content
    assert "KHÔNG chèn lại ảnh" in content
    assert "trả lời bằng lời theo luật 6, KHÔNG chèn ảnh nào" in content
    assert "HÃY chèn đúng mã đó" not in content
    assert "chèn lại ảnh" not in service._build_final_user_content("Có ảnh nào không?", "![Hình 5]({{IMG_1}})")


def test_pictures_already_shown_cannot_be_shown_again(monkeypatch):
    captured = {}

    async def fake_retrieve(question, entity_ids, *args):
        return "Đoạn ![Hình 7. Lược đồ](/historical-images/published/a.jpg) văn", ["Đoạn"]

    async def fake_llm(messages, expect_json=True, temperature=None):
        captured["last"] = messages[-1]["content"]
        return "Lược đồ ghi lại bãi cọc.", 10, 5

    monkeypatch.setattr(service, "retrieve_history_context", fake_retrieve)
    monkeypatch.setattr(service, "_call_llm", fake_llm)
    history = _history(("assistant", "![Hình 7. Lược đồ](/historical-images/published/a.jpg)\nĐây là lược đồ."))

    asyncio.run(service.generate_reply(_character(), None, "ảnh này là sao", history, skip_suggestions=True))

    assert "{{IMG_" not in captured["last"]
    assert "KHÔNG chèn ảnh nào" in captured["last"]


@pytest.mark.parametrize(
    ("question", "previous", "searched"),
    [("Còn mất năm nào?", "Ông sinh năm nào?", "Ngô Quyền: Ông sinh năm nào? Còn mất năm nào?"),
     ("Vì sao lại mất?", "Ông mất năm nào?", "Ngô Quyền: Ông mất năm nào? Vì sao lại mất?"),
     ("Tướng địch là ai?", "Ông sinh năm nào?", "Tướng địch là ai?"),
     ("Vì sao lại mất?", "Còn mất năm nào?", "Ngô Quyền: Còn mất năm nào? Vì sao lại mất?"),
     ("Còn mất năm nào?", None, "Còn mất năm nào?")],
)
def test_short_follow_ups_are_searched_with_the_question_before(monkeypatch, question, previous, searched):
    _stub_rerank(monkeypatch, ["Đoạn 1"])
    embedded = []

    async def fake_embedding(text):
        embedded.append(text)
        return [0.1]

    monkeypatch.setattr(service, "get_embedding_from_ollama", fake_embedding)

    asyncio.run(service.retrieve_history_context(question, ["char-1"], None, "Ngô Quyền", previous))

    assert embedded == [searched]


def test_previous_user_question_is_the_last_one_asked():
    history = _history(("user", "Ông sinh năm nào?"), ("assistant", "Năm 898."))
    assert service._previous_user_question(history) == "Ông sinh năm nào?"
    assert service._previous_user_question([]) is None


def test_poems_and_quotes_are_never_completed_by_the_model():
    content = service._build_final_user_content(
        "Đọc cho ta nghe bài Nam quốc sơn hà", "Nam quốc sơn hà Nam đế cư, Tiệt nhiên định phận tại thiên thư.")
    assert "chỉ đọc NGUYÊN VĂN những câu có trong DỮ LIỆU THAM KHẢO" in content
    assert "TUYỆT ĐỐI KHÔNG tự đặt thêm câu" in content


_LOOPING = (
    "Nam quốc sơn hà  \nTiệt nhiên định phận tại thiên thư  \nNhư hà nghịch lỗ lai xâm phạm  \n"
    + "Như hà nghịch lỗ lai xâm phạm  \n" * 8 + "Như hà"
)


def test_a_looping_reply_is_cut_after_its_first_line():
    assert service._drop_repeated_lines(_LOOPING) == (
        "Nam quốc sơn hà  \nTiệt nhiên định phận tại thiên thư  \nNhư hà nghịch lỗ lai xâm phạm"
    )


def test_ordinary_text_and_different_lines_pass_unchanged():
    text = "Ta chọn Bạch Đằng.\nNhư hà nghịch lỗ lai xâm phạm,\nNhữ đẳng hành khan thủ bại hư."
    assert service._drop_repeated_lines(text) == text


def test_the_guard_streams_a_new_line_as_soon_as_it_differs():
    guard = service._RepeatedLineGuard()
    assert guard.feed("Câu một\n") == "Câu một\n"
    assert guard.feed("Câu") == ""  # could still turn into "Câu một" again
    assert guard.feed(" h") == "Câu h"  # no longer the line before: released at once
    assert guard.feed("ai") == "ai"


def test_streamed_reply_drops_a_repeating_verse(monkeypatch):
    async def fake_retrieve(question, entity_ids, *args):
        return "Nam quốc sơn hà Nam đế cư.", ["Nam quốc sơn hà"]

    async def fake_stream(messages, temperature=None):
        for piece in [_LOOPING[i:i + 7] for i in range(0, len(_LOOPING), 7)]:
            yield piece
        yield {"prompt_tokens": 10, "completion_tokens": 50}

    monkeypatch.setattr(service, "retrieve_history_context", fake_retrieve)
    monkeypatch.setattr(service, "_call_llm_stream", fake_stream)

    async def collect():
        return [c async for c in service.generate_reply_stream(_character(), None, "Đọc lại bài thơ", [], skip_suggestions=True)]

    items = asyncio.run(collect())
    text = "".join(i for i in items if isinstance(i, str))
    assert text.count("Như hà nghịch lỗ lai xâm phạm") == 1
    assert items[-1]["completionTokens"] == 50


def test_suggestions_skip_questions_already_asked_and_near_copies(monkeypatch):
    captured = {}

    async def fake_llm(messages, expect_json=True, temperature=None):
        captured["prompt"] = messages[-1]["content"]
        return ("Ông khởi nghĩa ở đâu và năm nào?\nNgài khởi nghĩa tại đâu và khi nào?\n"
                "Ai báo tin cho quân Minh?\nAi là người báo tin cho quân Minh?\nTrận Chi Lăng diễn ra thế nào?"), 10, 5

    monkeypatch.setattr(service, "_call_llm", fake_llm)
    _stub_support(monkeypatch, {})

    questions, _, _ = asyncio.run(service._generate_suggested_questions(
        _character(), "Tư liệu", "Trả lời", ["char-1"], ["Ông khởi nghĩa ở đâu và khi nào?"]))

    assert questions == ["Ai báo tin cho quân Minh?", "Trận Chi Lăng diễn ra thế nào?"]
    assert "- Ông khởi nghĩa ở đâu và khi nào?" in captured["prompt"]


@pytest.mark.parametrize(
    ("a", "b", "same"),
    [("Ông khởi nghĩa ở đâu và năm nào?", "Ngài khởi nghĩa tại đâu và khi nào?", True),
     ("Tại sao chọn Nam Tây Nguyên làm hướng tấn công?", "Tại sao chọn Buôn Mê Thuột làm điểm huyệt?", False),
     ("Tướng địch là ai?", "Trận Bạch Đằng diễn ra năm nào?", False)],
)
def test_same_question_compares_meaningful_words(a, b, same):
    assert service._same_question(a, b) is same


def test_chinese_characters_slipped_into_a_reply_are_removed(monkeypatch):
    async def fake_retrieve(question, entity_ids, *args):
        return "Tư liệu", ["Tư liệu"]

    async def fake_stream(messages, temperature=None):
        for piece in ["Đó là nơi", "将士 hồn linh", " còn phù hộ."]:
            yield piece
        yield {"prompt_tokens": 10, "completion_tokens": 5}

    monkeypatch.setattr(service, "retrieve_history_context", fake_retrieve)
    monkeypatch.setattr(service, "_call_llm_stream", fake_stream)

    async def collect(question):
        return "".join(c for c in [c async for c in service.generate_reply_stream(
            _character(), None, question, [], skip_suggestions=True)] if isinstance(c, str))

    assert asyncio.run(collect("Vì sao đọc thơ ở đền?")) == "Đó là nơi hồn linh còn phù hộ."
    assert "将士" in asyncio.run(collect("Bản gốc chữ Hán của bài thơ là gì?"))


@pytest.mark.parametrize(
    ("question", "llm_reply", "expected"),
    [("ngai sinh nam nao", "Ngài sinh năm nào?", "Ngài sinh năm nào?"),
     ("ngai sinh nam nao", "Ngài sinh năm 898.", "ngai sinh nam nao"),
     ("ngai sinh nam nao", 'Câu đã thêm dấu:\n"Ngài sinh năm nào"', "Ngài sinh năm nào"),
     ("Ngài sinh năm nào?", "không được gọi", "Ngài sinh năm nào?"),
     ("938", "không được gọi", "938")],
)
def test_a_question_typed_without_diacritics_gets_them_back(monkeypatch, question, llm_reply, expected):
    async def fake_llm(messages, expect_json=True, temperature=None, **options):
        return llm_reply, 5, 5

    monkeypatch.setattr(service, "_call_llm", fake_llm)

    assert asyncio.run(service._with_diacritics(question)) == expected
