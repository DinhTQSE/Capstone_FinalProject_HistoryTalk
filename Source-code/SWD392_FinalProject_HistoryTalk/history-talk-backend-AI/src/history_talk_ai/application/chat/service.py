import json
import uuid
import logging
import asyncio
import io
import wave
import re
import time
import unicodedata
from typing import List
import httpx
import numpy as np
from supabase import create_client, Client

from history_talk_ai.common.config.settings import settings
from history_talk_ai.dataaccess.java_backend.character_schema import CharacterData
from history_talk_ai.dataaccess.java_backend.historical_context_schema import HistoricalContextData
from history_talk_ai.presentation.chat.schemas import MessageHistoryItem, ProcessDocumentRequest
from history_talk_ai.application.prompting.prompt_builder import (
    build_chat_system_prompt,
    build_suggestion_prompt,
    character_pronouns,
    build_title_system_prompt,
)

logger = logging.getLogger(__name__)

# ── Supabase Client ───────────────────────────────────────────────────────────
supabase: Client = create_client(settings.SUPABASE_URL, settings.SUPABASE_KEY)

# ── Ollama HTTP Client ────────────────────────────────────────────────────────
# Compared without diacritics, so "tóm tắt" and "tom tat" both match
_BROAD_QUESTION_KEYWORDS = (
    "tom tat", "tong quan", "tong hop", "toan bo", "toan canh", "toan dien",
    "ke lai", "dien bien", "trinh bay", "phan tich", "so sanh", "ca tran", "ca cuoc",
)

# Words of a question about pictures, and compounds that only look like them ("chiến tranh", "tình hình").
_IMAGE_WORDS_RE = re.compile(r"(?<!\w)(?:ảnh|hình|tranh|lược đồ|bản đồ|tượng|chân dung|minh họa|minh hoạ)(?!\w)")
_NOT_IMAGE_PHRASES_RE = re.compile(
    r"(?<!\w)(?:chiến tranh|đấu tranh|cạnh tranh|tranh giành|tranh chấp|tranh luận|tình hình|địa hình|hình thức|"
    r"hình thành|hình phạt|hình như|hiện tượng|tượng trưng|biểu tượng|ấn tượng|đối tượng)(?!\w)"
)
# "Ảnh này là sao?", "ảnh có ý nghĩa gì?" ask about the picture just shown; "có ảnh nào khác?" asks for new ones.
_SHOWN_IMAGE_HINT_RE = re.compile(
    r"(?<!\w)(?:này|đó|ấy|kia|trên|dưới|đầu|cuối|thứ nhất|thứ hai|thứ ba|thứ \d|cả hai|cả ba|hai ảnh|\d ảnh|"
    r"liên quan|giống|khác nhau|vừa rồi|vừa xong|ý nghĩa|là sao|là gì|nói gì|nói về|thể hiện|mô tả|miêu tả|giải thích)(?!\w)"
)
# "Còn mất năm nào?", "Vì sao lại mất?": short questions that only make sense after the one before
_SHORT_FOLLOW_UP_WORDS = 8
_FOLLOW_UP_START_RE = re.compile(r"^\s*(?:còn|vậy|thế|rồi|sau đó|vì sao|tại sao|sao)(?!\w)", re.IGNORECASE)
_SECOND_PERSON_RE = re.compile(r"(?<!\w)(?:ong|ngai|ba|anh|chi|bac|cu|ban|nguoi)(?!\w)")
_MORE_IMAGES_RE = re.compile(r"(?<!\w)(?:ảnh nào|tranh nào|ảnh khác|tranh khác|thêm ảnh|có ảnh)(?!\w)")
# A picture's chunk holds little more than its caption, so it scores low against "có ảnh nào không?":
# when pictures are asked for, chunks with one are read straight from the vector search instead of the reranker.
_IMAGE_SCAN_LIMIT = 40
_MAX_IMAGE_CHUNKS = 5


class SpeechUnavailableError(Exception):
    """The TTS server could not produce audio."""


class RagUnavailableError(Exception):
    """Documents could not be searched, so an answer would not be grounded in them."""


_CJK_PATTERN = re.compile(r"[\u3400-\u9fff\uf900-\ufaff]")

# Use a global client to reuse connections (Connection Pooling) for faster requests
# A short connect timeout makes a stopped GPU server fail in seconds instead of minutes
_LLM_TIMEOUT = httpx.Timeout(120.0, connect=5.0)
ollama_client = httpx.AsyncClient(
    timeout=_LLM_TIMEOUT,
    follow_redirects=True,
    headers={"ngrok-skip-browser-warning": "true", "User-Agent": "HistoryTalk-AI/1.0"}
)


def _ollama_url(path: str) -> str:
    return f"{settings.OLLAMA_BASE_URL.rstrip('/')}{path}"


def _vision_ollama_url(path: str) -> str:
    base_url = settings.VISION_OLLAMA_BASE_URL.strip() if settings.VISION_OLLAMA_BASE_URL else settings.OLLAMA_BASE_URL.strip()
    return f"{base_url.rstrip('/')}{path}"

async def _call_ollama(
    messages: list[dict],
    expect_json: bool = True,
    temperature: float | None = None,
    json_schema: dict | None = None,
    max_tokens: int | None = None,
) -> tuple[str, int, int]:
    """
    Make an async call to the Ollama endpoint. Returns (content, prompt_tokens, completion_tokens).
    A JSON schema, when given, constrains the output to it instead of to any JSON.
    """
    payload = {
        "model": settings.LLM_MODEL,
        "messages": messages,
        "stream": False,
        "think": False,
        "options": {
            "temperature": settings.LLM_TEMPERATURE if temperature is None else temperature,
            "num_predict": max_tokens or settings.LLM_MAX_TOKENS,
            "num_ctx": 8192,
            "repeat_penalty": 1.15,
        }
    }
    
    if expect_json:
        payload["format"] = json_schema or "json"

    auth = (settings.OLLAMA_USERNAME, settings.OLLAMA_PASSWORD) if settings.OLLAMA_USERNAME else None

    try:
        response = await ollama_client.post(
            _ollama_url("/api/chat"),
            json=payload,
            auth=auth
        )
        response.raise_for_status()
        data = response.json()
        content = data.get("message", {}).get("content", "")
        prompt_tokens = _scale_prompt_tokens(data.get("prompt_eval_count", 0))
        completion_tokens = data.get("eval_count", 0)
        return content, prompt_tokens, completion_tokens
    except Exception as e:
        logger.error(f"Failed to call Ollama: {e}")
        raise

async def _call_ollama_stream(messages: list[dict], temperature: float | None = None) -> tuple:
    """Make an async call to the Ollama endpoint with streaming enabled. Yields chunks and finally returns tokens."""
    payload = {
        "model": settings.LLM_MODEL,
        "messages": messages,
        "stream": True,
        "think": False,
        "options": {
            "temperature": settings.LLM_TEMPERATURE if temperature is None else temperature,
            "num_predict": settings.LLM_MAX_TOKENS,
            "num_ctx": 8192,
            "repeat_penalty": 1.15,
        }
    }
    
    auth = (settings.OLLAMA_USERNAME, settings.OLLAMA_PASSWORD) if settings.OLLAMA_USERNAME else None

    prompt_tokens = 0
    completion_tokens = 0

    try:
        async with ollama_client.stream(
            "POST",
            _ollama_url("/api/chat"),
            json=payload,
            auth=auth,
            timeout=_LLM_TIMEOUT
        ) as response:
            response.raise_for_status()
            async for line in response.aiter_lines():
                if not line:
                    continue
                try:
                    data = json.loads(line)
                    chunk = data.get("message", {}).get("content", "")
                    if chunk:
                        yield chunk
                    if data.get("done"):
                        prompt_tokens = _scale_prompt_tokens(data.get("prompt_eval_count", 0))
                        completion_tokens = data.get("eval_count", 0)
                except json.JSONDecodeError:
                    continue
    except Exception as e:
        logger.error(f"Failed to stream from Ollama: {e}")
        raise
        
    yield {"prompt_tokens": prompt_tokens, "completion_tokens": completion_tokens}

def _scale_prompt_tokens(prompt_tokens: int) -> int:
    """Users are charged a tenth of the prompt tokens, whichever provider answered."""
    return max(1, prompt_tokens // 10) if prompt_tokens > 0 else 0


# Parameters the external model rejected once are left out from then on, so only the first call pays the retry.
_EXTERNAL_OPTIONAL_PARAMS = ("temperature", "reasoning_effort", "stream_options", "response_format")
_EXTERNAL_MAX_ADAPTATIONS = 3
_external_dropped_params: set[str] = set()
_external_max_tokens_key = ["max_completion_tokens"]


def _external_headers() -> dict:
    api_key = settings.EXTERNAL_API_KEY or settings.GOOGLE_API_KEY
    return {"Authorization": f"Bearer {api_key}", "Content-Type": "application/json"}


def _external_url() -> str:
    return f"{settings.EXTERNAL_API_BASE_URL.rstrip('/')}/chat/completions"


def _external_payload(
    messages: list[dict], temperature: float | None, stream: bool, expect_json: bool, max_tokens: int | None = None
) -> dict:
    """The same request as the Ollama one, in OpenAI Chat Completions form."""
    payload = {
        "model": settings.LLM_MODEL,
        "messages": messages,
        "stream": stream,
        "temperature": settings.LLM_TEMPERATURE if temperature is None else temperature,
        _external_max_tokens_key[0]: max_tokens or settings.LLM_MAX_TOKENS,
    }
    # Ollama runs with thinking off; a reasoning model is kept as close to that as it allows.
    if settings.EXTERNAL_REASONING_EFFORT:
        payload["reasoning_effort"] = settings.EXTERNAL_REASONING_EFFORT
    if stream:
        # Without this, OpenAI-compatible APIs send no usage when streaming and the turn would cost nothing.
        payload["stream_options"] = {"include_usage": True}
    if expect_json:
        payload["response_format"] = {"type": "json_object"}
    for param in _external_dropped_params:
        payload.pop(param, None)
    return payload


def _adapt_external_request(error_body: str) -> bool:
    """Adjusts future requests to a 400 naming a parameter. Returns True when the request is worth retrying."""
    text = error_body.lower()
    current_key = _external_max_tokens_key[0]
    if current_key in text and current_key == "max_completion_tokens":
        logger.warning("External LLM rejected max_completion_tokens, using max_tokens instead.")
        _external_max_tokens_key[0] = "max_tokens"
        return True
    for param in _EXTERNAL_OPTIONAL_PARAMS:
        if param in text and param not in _external_dropped_params:
            logger.warning(f"External LLM rejected '{param}', leaving it out from now on.")
            _external_dropped_params.add(param)
            return True
    return False


async def _call_external(
    messages: list[dict],
    expect_json: bool = True,
    temperature: float | None = None,
    json_schema: dict | None = None,
    max_tokens: int | None = None,
) -> tuple[str, int, int]:
    """
    Make an async call to an external OpenAI-compatible API (e.g. OpenAI on Amazon Bedrock, Gemini, Groq).
    Not every model takes a JSON schema, so callers describe the shape in the prompt and validate the reply.
    """
    try:
        for attempt in range(_EXTERNAL_MAX_ADAPTATIONS + 1):
            response = await ollama_client.post(
                _external_url(),
                json=_external_payload(messages, temperature, stream=False, expect_json=expect_json, max_tokens=max_tokens),
                headers=_external_headers(),
            )
            if response.status_code == 400 and attempt < _EXTERNAL_MAX_ADAPTATIONS and _adapt_external_request(response.text):
                continue
            if response.status_code >= 400:
                logger.error(f"External LLM returned {response.status_code}: {response.text[:300]}")
            response.raise_for_status()
            data = response.json()
            content = data["choices"][0]["message"].get("content") or ""
            usage = data.get("usage") or {}
            return (
                content,
                _scale_prompt_tokens(usage.get("prompt_tokens", 0)),
                usage.get("completion_tokens", 0),
            )
    except Exception as e:
        logger.error(f"Failed to call external API: {e}")
        raise


async def _call_external_stream(messages: list[dict], temperature: float | None = None) -> tuple:
    """Make an async call to an external API with streaming enabled. Yields chunks and finally returns tokens."""
    prompt_tokens = 0
    completion_tokens = 0

    try:
        for attempt in range(_EXTERNAL_MAX_ADAPTATIONS + 1):
            async with ollama_client.stream(
                "POST",
                _external_url(),
                json=_external_payload(messages, temperature, stream=True, expect_json=False),
                headers=_external_headers(),
                timeout=_LLM_TIMEOUT,
            ) as response:
                if response.status_code >= 400:
                    body = (await response.aread()).decode("utf-8", "replace")
                    if response.status_code == 400 and attempt < _EXTERNAL_MAX_ADAPTATIONS and _adapt_external_request(body):
                        continue
                    logger.error(f"External LLM returned {response.status_code}: {body[:300]}")
                response.raise_for_status()
                async for line in response.aiter_lines():
                    if not line or not line.startswith("data:"):
                        continue
                    data_str = line[5:].strip()
                    if data_str == "[DONE]":
                        break
                    try:
                        data = json.loads(data_str)
                    except json.JSONDecodeError:
                        continue
                    choices = data.get("choices") or []
                    if choices:
                        chunk = (choices[0].get("delta") or {}).get("content")
                        if chunk:
                            yield chunk
                    # Usage arrives in the last chunk, which has no choices.
                    usage = data.get("usage")
                    if usage:
                        prompt_tokens = _scale_prompt_tokens(usage.get("prompt_tokens", 0))
                        completion_tokens = usage.get("completion_tokens", 0)
                break
    except Exception as e:
        logger.error(f"Failed to stream from external API: {e}")
        raise

    yield {"prompt_tokens": prompt_tokens, "completion_tokens": completion_tokens}


def _is_broad_question(question: str) -> bool:
    """A question about a whole event needs more chunks than a question about one fact."""
    decomposed = unicodedata.normalize("NFD", question.lower().replace("đ", "d"))
    plain = "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")
    return any(keyword in plain for keyword in _BROAD_QUESTION_KEYWORDS)


def _asks_for_images(question: str) -> bool:
    text = unicodedata.normalize("NFC", question.lower())
    return bool(_IMAGE_WORDS_RE.search(_NOT_IMAGE_PHRASES_RE.sub(" ", text)))


def _shown_images_asked_about(question: str, message_history: List[MessageHistoryItem]) -> List[tuple[str, str]]:
    """
    (caption, url) of the pictures in the character's last reply that had any, top to bottom, when the question
    is about them ("ảnh này", "ảnh dưới", "2 ảnh này"). Which of them is meant is left to the model.
    """
    text = unicodedata.normalize("NFC", question.lower())
    if not _asks_for_images(question) or not _SHOWN_IMAGE_HINT_RE.search(text) or _MORE_IMAGES_RE.search(text):
        return []
    for item in reversed(message_history):
        if item.role.lower() == "assistant":
            shown = _COMPLETE_MD_IMG_RE.findall(item.content or "")
            if shown:
                return list(dict.fromkeys(shown))
    return []


class _RepeatedLineGuard:
    """
    Drops a line identical to the one before, as when the model gets stuck repeating a verse, and stops the
    output once it has repeated twice. Text still streams at once: a line is held back only while it reads the
    same as the previous line so far.
    """

    _MAX_REPEATS = 2

    def __init__(self) -> None:
        self._previous: str | None = None
        self._current = ""
        self._holding = False
        self._repeats = 0
        self.stopped = False

    def feed(self, text: str) -> str:
        out = []
        for ch in text:
            if self.stopped:
                break
            if ch == "\n":
                line = self._current.strip().lower()
                if line and line == self._previous:
                    self._repeats += 1
                    self.stopped = self._repeats >= self._MAX_REPEATS
                else:
                    if self._holding:
                        out.append(self._current)
                    out.append("\n")
                    if line:
                        self._previous = line
                        self._repeats = 0
                self._current = ""
                self._holding = self._previous is not None
                continue
            self._current += ch
            if self._holding:
                # Trailing spaces (a markdown line break) do not make a repeated line different
                if not self._previous.startswith(self._current.strip().lower()):
                    out.append(self._current)
                    self._holding = False
            else:
                out.append(ch)
        return "".join(out)

    def finish(self) -> str:
        if self.stopped or not self._holding or not self._current:
            return ""
        return "" if self._current.strip().lower() == self._previous else self._current


def _drop_repeated_lines(text: str) -> str:
    guard = _RepeatedLineGuard()
    return (guard.feed(text) + guard.finish()).rstrip()


def _asked_questions(message_history: List[MessageHistoryItem], user_message: str) -> List[str]:
    """What the learner has asked so far, the current question included."""
    return [item.content for item in message_history if item.role.lower() == "user" and item.content] + [user_message]


# Chinese characters the model sometimes slips into Vietnamese ("nơi将士 hồn linh"); kept when the Hán text is asked for
_CJK_RE = re.compile(r"[一-鿿]+")
_HAN_TEXT_RE = re.compile(r"chữ hán|hán tự|nguyên bản|nguyên văn chữ|bản gốc", re.IGNORECASE)


def _keeps_han_text(user_message: str) -> bool:
    return bool(_HAN_TEXT_RE.search(user_message) or _CJK_RE.search(user_message))


def _previous_user_question(message_history: List[MessageHistoryItem]) -> str | None:
    for item in reversed(message_history):
        if item.role.lower() == "user" and (item.content or "").strip():
            return item.content.strip()
    return None


def _plain_words(text: str) -> str:
    """Lowercase without diacritics, so "ngai" typed in a hurry and "ngại" restored by mistake still read as "ngài"."""
    decomposed = unicodedata.normalize("NFD", text.lower().replace("đ", "d"))
    return "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")


def _without_marks(text: str) -> str:
    return "".join(re.findall(r"\w", _plain_words(text)))


async def _with_diacritics(user_message: str) -> str:
    """
    "ngai sinh nam nao" finds no document, and with none the character makes up an answer, so a question typed
    without diacritics gets them back first. The result is used only when it is the same words, marks aside.
    """
    if not user_message.isascii() or not re.search(r"[a-zA-Z]", user_message):
        return user_message
    prompt = (
        "Chép lại câu trong ngoặc kép, chỉ thêm dấu tiếng Việt, giữ nguyên từng chữ và thứ tự. "
        "KHÔNG trả lời câu hỏi. Câu không phải tiếng Việt thì chép lại nguyên văn. Chỉ in ra câu đã thêm dấu.\n"
        'Ví dụ: "ong sinh nam nao" -> Ông sinh năm nào\n\n'
        f'"{user_message}"'
    )
    try:
        restored, _, _ = await _call_llm([{"role": "user", "content": prompt}], expect_json=False, temperature=0)
    except Exception as e:
        logger.warning(f"Failed to restore diacritics: {e}")
        return user_message
    # The model sometimes wraps the sentence in a label or quotes, so any line or quoted part that matches will do
    target = _without_marks(user_message)
    for part in [restored, *restored.splitlines(), *re.findall(r'"([^"]+)"', restored)]:
        part = part.split("->")[-1].strip().strip('"“”').strip()
        if part and _without_marks(part) == target:
            return part
    logger.info(f"Diacritics not restored for {user_message!r}: {restored[:80]!r}")
    return user_message


def _history_content(content: str) -> str:
    """Earlier pictures as words: a URL left in the history gets copied into answers that never asked for one."""
    return _COMPLETE_MD_IMG_RE.sub(r"(đã cho xem ảnh: \1)", content or "")


def _contains_cjk(text: str) -> bool:
    return _CJK_PATTERN.search(text) is not None


async def _call_provider(messages: list[dict], expect_json: bool, temperature: float | None, **options) -> tuple[str, int, int]:
    if settings.LLM_PROVIDER.lower() in ("external", "google"):
        return await _call_external(messages, expect_json, temperature, **options)
    return await _call_ollama(messages, expect_json, temperature, **options)


async def _call_llm(
    messages: list[dict], expect_json: bool = True, temperature: float | None = None, **options
) -> tuple[str, int, int]:
    """
    Call the configured provider, retrying once if the reply leaks Chinese into a Vietnamese conversation.
    options are json_schema and max_tokens, passed on to the provider.
    """
    content, prompt_tokens, completion_tokens = await _call_provider(messages, expect_json, temperature, **options)

    # Sources may legitimately quote Hán characters, in which case the reply may quote them too.
    if not _contains_cjk(content) or any(_contains_cjk(m.get("content", "")) for m in messages):
        return content, prompt_tokens, completion_tokens

    logger.warning("LLM reply contains Chinese characters, retrying once.")
    content, retry_prompt_tokens, retry_completion_tokens = await _call_provider(messages, expect_json, temperature, **options)
    if _contains_cjk(content):
        raise ValueError("LLM reply still contains Chinese characters after retrying.")
    return content, prompt_tokens + retry_prompt_tokens, completion_tokens + retry_completion_tokens

async def _call_llm_stream(messages: list[dict], temperature: float | None = None) -> tuple:
    """Router to stream from either Ollama or External API based on settings."""
    if settings.LLM_PROVIDER.lower() in ("external", "google"):
        async for chunk in _call_external_stream(messages, temperature):
            yield chunk
    else:
        async for chunk in _call_ollama_stream(messages, temperature):
            yield chunk

class _PcmDownsampler:
    """Averages every `factor` samples of 16-bit mono PCM, keeping partial samples between chunks."""

    def __init__(self, factor: int):
        self._frame = factor * 2
        self._pending = b""

    def feed(self, chunk: bytes) -> bytes:
        data = self._pending + chunk
        usable = len(data) - len(data) % self._frame
        self._pending = data[usable:]
        if not usable:
            return b""
        samples = np.frombuffer(data[:usable], dtype="<i2").reshape(-1, self._frame // 2)
        return samples.mean(axis=1).round().astype("<i2").tobytes()


def _downsample_factor() -> int:
    factor = settings.TTS_SOURCE_SAMPLE_RATE // settings.TTS_OUTPUT_SAMPLE_RATE
    return max(1, factor)


_MD_IMAGE_SPEECH_RE = re.compile(r"!\[[^\]]*\](?:\([^)]*\)?)?")
_MD_INCOMPLETE_IMAGE_RE = re.compile(r"!\[[^\]]*(?:\([^)]*)?")
_HIST_IMAGE_PATH_RE = re.compile(r"/historical-images/\S+", re.IGNORECASE)
_ORPHAN_IMAGE_EXT_RE = re.compile(r"[a-zA-Z0-9_-]+\.(?:jpg|jpeg|png|webp|gif)\)?", re.IGNORECASE)
_RAW_URL_SPEECH_RE = re.compile(r"https?://\S+")
_IMG_PLACEHOLDER_SPEECH_RE = re.compile(r"\{\{IMG_\d+\}\}")


def sanitize_text_for_speech(text: str) -> str:
    """Strip Markdown image links, relative image paths, and raw URLs so TTS never reads URLs aloud."""
    if not text:
        return ""
    cleaned = _MD_IMAGE_SPEECH_RE.sub("", text)
    cleaned = _MD_INCOMPLETE_IMAGE_RE.sub("", cleaned)
    cleaned = _HIST_IMAGE_PATH_RE.sub("", cleaned)
    cleaned = _ORPHAN_IMAGE_EXT_RE.sub("", cleaned)
    cleaned = _IMG_PLACEHOLDER_SPEECH_RE.sub("", cleaned)
    cleaned = _RAW_URL_SPEECH_RE.sub("", cleaned)
    cleaned = re.sub(r"\(\s*\)", "", cleaned)
    cleaned = re.sub(r"\[\s*\]", "", cleaned)
    cleaned = re.sub(r"\s{2,}", " ", cleaned).strip()
    return cleaned or text.strip()


async def open_speech_stream(text: str, voice: str) -> httpx.Response:
    """Start streaming raw PCM from the TTS server. Fails before any audio is sent to the client."""
    clean_text = sanitize_text_for_speech(text)
    auth = (settings.OLLAMA_USERNAME, settings.OLLAMA_PASSWORD) if settings.OLLAMA_USERNAME else None
    request = ollama_client.build_request(
        "POST",
        _ollama_url("/v1/audio/speech"),
        json={"model": settings.TTS_MODEL, "input": clean_text, "voice": voice, "response_format": "pcm"},
    )
    try:
        response = await ollama_client.send(request, auth=auth, stream=True)
    except Exception as e:
        logger.error(f"TTS request failed: {e}")
        raise SpeechUnavailableError("Dịch vụ giọng đọc đang không khả dụng. Vui lòng thử lại sau.") from e

    if response.status_code >= 400:
        await response.aread()
        await response.aclose()
        logger.error(f"TTS server returned {response.status_code}: {response.text[:200]}")
        raise SpeechUnavailableError("Dịch vụ giọng đọc đang không khả dụng. Vui lòng thử lại sau.")
    return response


async def iter_speech_pcm(response: httpx.Response):
    """Yield 16-bit mono PCM at TTS_OUTPUT_SAMPLE_RATE as soon as the TTS server produces it."""
    downsampler = _PcmDownsampler(_downsample_factor())
    try:
        async for chunk in response.aiter_bytes():
            pcm = downsampler.feed(chunk)
            if pcm:
                yield pcm
    finally:
        await response.aclose()


async def synthesize_speech(text: str, voice: str) -> bytes:
    """Return the whole sentence as a WAV file at TTS_OUTPUT_SAMPLE_RATE."""
    response = await open_speech_stream(text, voice)
    try:
        pcm = b"".join([chunk async for chunk in iter_speech_pcm(response)])
    except Exception as e:
        logger.error(f"TTS stream failed: {e}")
        raise SpeechUnavailableError("Dịch vụ giọng đọc đang không khả dụng. Vui lòng thử lại sau.") from e

    if not pcm:
        raise SpeechUnavailableError("Dịch vụ giọng đọc không trả về âm thanh.")

    buffer = io.BytesIO()
    with wave.open(buffer, "wb") as wav:
        wav.setnchannels(1)
        wav.setsampwidth(2)
        wav.setframerate(settings.TTS_OUTPUT_SAMPLE_RATE)
        wav.writeframes(pcm)
    return buffer.getvalue()


async def get_embedding_from_ollama(text: str, max_retries: int = 3) -> List[float]:
    """Get embedding vector for a given text from Ollama with retries."""
    if not text or not text.strip():
        return []
        
    payload = {
        "model": "bge-m3",
        "prompt": text
    }
    auth = (settings.OLLAMA_USERNAME, settings.OLLAMA_PASSWORD) if settings.OLLAMA_USERNAME else None

    for attempt in range(max_retries):
        try:
            response = await ollama_client.post(_ollama_url("/api/embeddings"), json=payload, auth=auth)
            if response.status_code == 404:
                # Fallback to Ollama /api/embed endpoint
                embed_payload = {"model": "bge-m3", "input": text}
                response = await ollama_client.post(_ollama_url("/api/embed"), json=embed_payload, auth=auth)
                response.raise_for_status()
                data = response.json()
                embeddings = data.get("embeddings", [])
                if embeddings and isinstance(embeddings, list) and len(embeddings) > 0:
                    return embeddings[0] if isinstance(embeddings[0], list) else embeddings
            else:
                response.raise_for_status()
                data = response.json()
                embedding = data.get("embedding", [])
                if embedding:
                    return embedding
        except (httpx.ConnectError, httpx.ConnectTimeout) as e:
            logger.error(f"Cannot reach the LLM server for embedding: {e}")
            return []
        except Exception as e:
            logger.warning(f"Ollama embedding attempt {attempt + 1}/{max_retries} failed: {e}")
            if attempt < max_retries - 1:
                await asyncio.sleep(1.0 * (attempt + 1))  # Exponential backoff
                
    logger.error("All attempts to get embedding from Ollama failed.")
    return []


async def get_embeddings_batch(
    texts: List[str],
    batch_size: int = 32,
    max_retries: int = 3,
) -> List[List[float]]:
    """Batch-generate embedding vectors via Ollama /api/embed with per-item fallback."""
    if not texts:
        return []

    results: List[List[float]] = [[] for _ in texts]
    non_empty_indices = [i for i, t in enumerate(texts) if t and t.strip()]
    if not non_empty_indices:
        return results

    auth = (settings.OLLAMA_USERNAME, settings.OLLAMA_PASSWORD) if settings.OLLAMA_USERNAME else None
    effective_batch_size = max(1, batch_size)
    batches = [
        non_empty_indices[i:i + effective_batch_size]
        for i in range(0, len(non_empty_indices), effective_batch_size)
    ]
    batch_sem = asyncio.Semaphore(4)

    async def fallback_single(indices: List[int]) -> List[List[float]]:
        single_sem = asyncio.Semaphore(10)

        async def _one(idx: int) -> List[float]:
            async with single_sem:
                return await get_embedding_from_ollama(texts[idx], max_retries=max_retries)

        return await asyncio.gather(*[_one(idx) for idx in indices])

    async def process_batch(indices: List[int]) -> tuple[List[int], List[List[float]]]:
        batch_texts = [texts[idx] for idx in indices]
        embed_payload = {"model": "bge-m3", "input": batch_texts}
        async with batch_sem:
            for attempt in range(max_retries):
                try:
                    response = await ollama_client.post(
                        _ollama_url("/api/embed"),
                        json=embed_payload,
                        auth=auth,
                    )
                    if response.status_code == 404:
                        logger.info("Ollama /api/embed not available; falling back to /api/embeddings")
                        return indices, await fallback_single(indices)
                    response.raise_for_status()
                    data = response.json()
                    embeddings = data.get("embeddings", [])
                    if isinstance(embeddings, list) and len(embeddings) == len(indices):
                        normalized = [
                            emb if isinstance(emb, list) else []
                            for emb in embeddings
                        ]
                        return indices, normalized
                    raise ValueError(
                        f"Unexpected embeddings length: got {len(embeddings) if isinstance(embeddings, list) else type(embeddings)}, expected {len(indices)}"
                    )
                except (httpx.ConnectError, httpx.ConnectTimeout) as e:
                    logger.error(f"Cannot reach the LLM server for batch embedding: {e}")
                    return indices, [[] for _ in indices]
                except Exception as e:
                    logger.warning(f"Ollama batch embedding attempt {attempt + 1}/{max_retries} failed: {e}")
                    if attempt < max_retries - 1:
                        await asyncio.sleep(1.0 * (attempt + 1))

        logger.warning("Batch embedding retries exhausted; falling back to single-item embeddings for batch.")
        return indices, await fallback_single(indices)

    batch_outputs = await asyncio.gather(*[process_batch(b) for b in batches])
    for indices, embeddings in batch_outputs:
        for idx, emb in zip(indices, embeddings):
            results[idx] = emb

    return results

async def retrieve_history_context(
    user_question: str,
    entity_ids: List[str],
    shown_image_urls: List[str] | None = None,
    subject: str | None = None,
    previous_question: str | None = None,
) -> tuple[str, List[str]]:
    """
    Retrieve history context from Supabase VectorChunk and rerank via the LLM server.
    "Quê ông ở đâu?" says nothing of who "ông" is, so the character's name (subject) is added to such a search.
    A short follow-up ("Còn mất năm nào?" after "Ông sinh năm nào?") is searched together with the question before.
    """
    search_query = user_question
    follow_up = bool(
        previous_question
        and len(user_question.split()) <= _SHORT_FOLLOW_UP_WORDS
        and _FOLLOW_UP_START_RE.match(user_question)
    )
    if follow_up:
        search_query = f"{previous_question} {user_question}"
    # A short follow-up rarely names anyone ("Vì sao lại mất?" after "Còn mất năm nào?"), so it gets the name too
    if subject and (follow_up or _SECOND_PERSON_RE.search(_plain_words(search_query))) and subject.lower() not in search_query.lower():
        search_query = f"{subject}: {search_query}"
    query_vector = await get_embedding_from_ollama(search_query)
    if not query_vector:
        raise RagUnavailableError("Không kết nối được máy chủ AI để tra cứu tư liệu. Vui lòng thử lại sau.")

    try:
        response = supabase.schema(settings.SUPABASE_SCHEMA).rpc(
            "match_history_chunks",
            {
                "query_embedding": query_vector,
                "match_limit": 10, # Lấy nhiều hơn để rerank
                "filter_entity_ids": entity_ids
            }
        ).execute()
        
        chunks = response.data
        if not chunks:
            return "", []
        texts = [chunk.get("content", "") for chunk in chunks if chunk.get("content")]
        
        # Gọi sang LLM server để Rerank
        try:
            auth = (settings.OLLAMA_USERNAME, settings.OLLAMA_PASSWORD) if settings.OLLAMA_USERNAME else None
            rerank_res = await ollama_client.post(
                _ollama_url("/api/rerank"),
                json={"query": search_query, "documents": texts},
                auth=auth,
            )
            rerank_res.raise_for_status()
            is_broad = _is_broad_question(user_question)
            top_k = settings.RAG_TOP_K_BROAD if is_broad else settings.RAG_TOP_K
            top_docs = rerank_res.json().get("top_docs", [])[:top_k]
            # A general question scores low against every specific chunk, which does not make them irrelevant.
            if is_broad and not top_docs:
                top_docs = texts[:top_k]
        except Exception as e:
            logger.error(f"Rerank API failed: {e}. Fallback to top 2.")
            top_docs = texts[:2]

        if _asks_for_images(user_question):
            image_docs = _image_chunks(query_vector, entity_ids, shown_image_urls or [])
            top_docs = image_docs + [doc for doc in top_docs if doc not in image_docs]

        context_str = "\n\n".join(top_docs)
        return context_str, top_docs
    except Exception as e:
        logger.error(f"Supabase RPC error: {e}")
        raise RagUnavailableError("Không tra cứu được tư liệu lịch sử. Vui lòng thử lại sau.") from e


def _image_chunks(query_vector: List[float], entity_ids: List[str], shown_image_urls: List[str]) -> List[str]:
    """
    Closest chunks that hold a picture, those of the pictures asked about first.
    Pictures only add to an answer, so a failed lookup leaves them out.
    """
    try:
        response = supabase.schema(settings.SUPABASE_SCHEMA).rpc(
            "match_history_chunks",
            {"query_embedding": query_vector, "match_limit": _IMAGE_SCAN_LIMIT, "filter_entity_ids": entity_ids},
        ).execute()
    except Exception as e:
        logger.warning(f"Could not look up picture chunks: {e}")
        return []
    contents = [row.get("content") or "" for row in response.data or []]
    with_image = [content for content in contents if _RAG_IMAGE_URL_RE.search(content)]
    with_image.sort(key=lambda content: not any(url in content for url in shown_image_urls))
    return with_image[:_MAX_IMAGE_CHUNKS]


_RAG_IMAGE_URL_RE = re.compile(
    r"(?:https?://[^\s)\]]+|/historical-images/(?:staging|published)/[^\s)\]]+)\.(?:jpg|jpeg|png|webp|gif)",
    re.IGNORECASE,
)
_SUPABASE_HIST_IMG_RE = re.compile(
    r"https?://[^\s)\]]+/storage/v1/object/public/[^/]+/(staging|published)/historical-images/([a-zA-Z0-9_.-]+)",
    re.IGNORECASE,
)
_BROKEN_MD_IMG_NEWLINE_RE = re.compile(r"!\[([^\]]*)\]\s+\(([^)]+)\)")
_LINK_TO_IMG_TAG_RE = re.compile(r"(?<!!)\[([^\]]*)\]\s*\(\s*(\{\{IMG_\d+\}\})\s*\)")
_COMPLETE_MD_IMG_RE = re.compile(r"!\[([^\]]*)\]\(([^)]+)\)")
_IMG_TAG_RE = re.compile(r"\{\{IMG_\d+\}\}")
_TRUNCATED_MD_IMG_END_RE = re.compile(r"!\[[^\]]*\](?:\s*\([^)]*)?$")
_UNCLOSED_MD_IMG_TAIL_RE = re.compile(r"^!\[[^\]]*(?:\]\s*(?:\([^)]*)?)?$")
_UNCLOSED_MD_LINK_TAIL_RE = re.compile(r"^\[[^\]]*(?:\]\s*(?:\([^)]*)?)?$")
_MAX_HOLD_MD_IMG_LEN = 400
_MAX_HOLD_MD_LINK_LEN = 200
_MAX_HOLD_BRACE_LEN = 24


def _to_relative_historical_image(url: str) -> str:
    """Convert any full Supabase historical image URL to a clean relative path /historical-images/<folder>/<file>."""
    return _SUPABASE_HIST_IMG_RE.sub(r"/historical-images/\1/\2", url)


def _sanitize_image_alt(alt_text: str) -> str:
    """
    Strip parentheses, brackets, and newlines from markdown image alt text.
    The frontend pops streamed images atomically via indexOf(')'), so any ')' inside [alt]
    would split the tag and cause the image URL to stream character by character.
    """
    if not alt_text:
        return ""
    cleaned = re.sub(
        r"\s*\(([^()]*)\)",
        lambda m: f" - {m.group(1).strip()}" if m.group(1).strip() else "",
        alt_text,
    )
    cleaned = cleaned.replace("(", " ").replace(")", " ").replace("[", " ").replace("]", " ")
    cleaned = re.sub(r"\s+", " ", cleaned).strip(" -")
    return cleaned


def _compress_rag_images(rag_context: str) -> tuple[str, dict[str, str]]:
    """
    Replace image URLs/paths in rag_context with short placeholders {{IMG_1}}, {{IMG_2}}...
    Maps each placeholder to its clean relative path (/historical-images/...) so Supabase URLs are never exposed.
    """
    if not rag_context:
        return "", {}
    url_to_tag: dict[str, str] = {}
    tag_to_url: dict[str, str] = {}

    def _replacer(match: re.Match) -> str:
        raw_url = match.group(0)
        normalized_url = _to_relative_historical_image(raw_url)
        if normalized_url not in url_to_tag:
            tag = f"{{{{IMG_{len(url_to_tag) + 1}}}}}"
            url_to_tag[normalized_url] = tag
            tag_to_url[tag] = normalized_url
        return url_to_tag[normalized_url]

    compressed = _RAG_IMAGE_URL_RE.sub(_replacer, rag_context)
    return compressed, tag_to_url


def _resolve_completed_md_images(text: str, tag_to_url: dict[str, str]) -> str:
    """
    Normalize and validate completed markdown image tags inside text without touching
    incomplete tail sequences:
    1. Collapse accidental newlines/spaces between ![alt] and (url).
    2. Upgrade [alt]({{IMG_n}}) missing the leading '!' into ![alt]({{IMG_n}}).
    3. Expand {{IMG_n}} inside ![alt](...) and sanitize alt text so it contains no ')'.
    4. Strip any hallucinated/unverified markdown image URL not in tag_to_url.
    """
    if not text:
        return ""
    cleaned = _BROKEN_MD_IMG_NEWLINE_RE.sub(r"![\1](\2)", text)
    if tag_to_url:
        cleaned = _LINK_TO_IMG_TAG_RE.sub(r"![\1](\2)", cleaned)

    allowed_urls = set(tag_to_url.values())

    def _validate_md_image(match: re.Match) -> str:
        alt_text = _sanitize_image_alt(match.group(1))
        raw_target = match.group(2).strip()
        expanded_target = tag_to_url.get(raw_target, raw_target)
        normalized_target = _to_relative_historical_image(expanded_target)
        if normalized_target in allowed_urls:
            return f"![{alt_text}]({normalized_target})"
        logger.warning(f"Stripped hallucinated or unverified image URL from LLM reply: {raw_target}")
        return ""

    return _COMPLETE_MD_IMG_RE.sub(_validate_md_image, cleaned)


def _wrap_bare_img_tags(text: str, tag_to_url: dict[str, str]) -> str:
    """Convert any standalone {{IMG_n}} outside markdown image syntax into a complete image tag."""
    if not text or "{{IMG_" not in text:
        return text

    def _replace_bare(match: re.Match) -> str:
        tag = match.group(0)
        real_url = tag_to_url.get(tag)
        if real_url:
            return f"![Ảnh tư liệu]({real_url})"
        return ""

    return _IMG_TAG_RE.sub(_replace_bare, text)


def _find_stream_hold_index(buffer: str, has_images: bool) -> int:
    """
    Return the earliest index in buffer that belongs to an incomplete image tag or placeholder
    and must be held until more tokens arrive, or -1 if the entire buffer is safe to emit.
    """
    if not buffer:
        return -1

    hold_idx = -1

    def _hold_from(idx: int) -> None:
        nonlocal hold_idx
        if idx >= 0:
            hold_idx = min(hold_idx, idx) if hold_idx != -1 else idx

    # 1. Hold an unclosed markdown image `![...` (including `![alt]\n(` waiting for url + `)`)
    last_bang_bracket = buffer.rfind("![")
    if last_bang_bracket != -1:
        tail = buffer[last_bang_bracket:]
        if (
            len(tail) <= _MAX_HOLD_MD_IMG_LEN
            and not _COMPLETE_MD_IMG_RE.match(tail)
            and _UNCLOSED_MD_IMG_TAIL_RE.match(tail)
        ):
            _hold_from(last_bang_bracket)

    # 2. Hold a trailing standalone `!` in case the next token starts with `[`
    if buffer.endswith("!"):
        _hold_from(len(buffer) - 1)

    # 3. When RAG has images, hold an unclosed `[alt...` in case LLM writes `[alt]({{IMG_n}})` without `!`
    if has_images:
        last_bracket = buffer.rfind("[")
        if last_bracket != -1 and (last_bracket == 0 or buffer[last_bracket - 1] != "!"):
            tail = buffer[last_bracket:]
            if len(tail) <= _MAX_HOLD_MD_LINK_LEN and _UNCLOSED_MD_LINK_TAIL_RE.match(tail):
                _hold_from(last_bracket)

    # 4. Hold incomplete `{{...` (until `}}` arrives) or a trailing single `{`
    last_double_brace = buffer.rfind("{{")
    if last_double_brace != -1:
        tail = buffer[last_double_brace:]
        if "}}" not in tail and len(tail) <= _MAX_HOLD_BRACE_LEN:
            _hold_from(last_double_brace)

    if buffer.endswith("{") and not buffer.endswith("{{"):
        _hold_from(len(buffer) - 1)

    return hold_idx


def _expand_and_clean_reply_images(text: str, tag_to_url: dict[str, str], *, strip_result: bool = True) -> str:
    """
    1. Collapse accidental newlines/spaces between ![alt] and (url).
    2. Upgrade [alt]({{IMG_n}}) without '!' and expand {{IMG_n}} to clean relative URLs.
    3. Sanitize alt text (no parentheses) and strip hallucinated/unverified image URLs.
    4. Wrap any remaining standalone {{IMG_n}} into a valid image tag.
    5. Strip any truncated/unclosed ![alt](https://... at the end of the reply.
    """
    if not text:
        return ""
    cleaned = _resolve_completed_md_images(text, tag_to_url)
    cleaned = _wrap_bare_img_tags(cleaned, tag_to_url)
    cleaned = _TRUNCATED_MD_IMG_END_RE.sub("", cleaned)
    return cleaned.strip() if strip_result else cleaned


def _build_final_user_content(
    user_message: str,
    rag_context: str,
    self_pronoun: str = "ta",
    shown_images: List[str] | None = None,
    asks_for_images: bool = False,
) -> str:
    """Put the grounding rules next to the question, where the model follows them most closely."""
    no_picture_rule = (
        f"Người dùng muốn xem ảnh nhưng không có ảnh nào: nói ngắn gọn rằng {self_pronoun} hiện chưa có tranh ảnh nào "
        "về việc này để cho xem (KHÔNG nói 'Sử sách không ghi chép rõ'). KHÔNG chèn ảnh."
    )
    if not rag_context and asks_for_images:
        return f"[KHÔNG TÌM THẤY TƯ LIỆU CHO CÂU NÀY]\nLỆNH: {no_picture_rule}\n\nCÂU HỎI CỦA NGƯỜI DÙNG: {user_message}"
    if not rag_context:
        return (
            "[KHÔNG TÌM THẤY TƯ LIỆU CHO CÂU NÀY]\n"
            "LỆNH: Chỉ dùng THÔNG TIN LỊCH SỬ CỦA BẠN. Chào hỏi hoặc chuyện thường ngày thì trả lời tự nhiên. "
            "Hỏi về sự kiện, con số, tên người, địa danh hay đời tư (sở thích, món ăn, ngoại hình, thói quen) không có ở đó "
            "thì KHÔNG bịa chi tiết: nói tự nhiên bằng giọng của mình "
            f"rằng {self_pronoun} không nhớ rõ việc ấy (đổi cách nói, đừng lặp câu đã dùng trước đó, đừng chỉ nói "
            f"'Sử sách không ghi chép rõ'), rồi mời người dùng hỏi về những việc {self_pronoun} từng làm. "
            "TUYỆT ĐỐI KHÔNG tự tạo thẻ ảnh ![]() khi không có tư liệu.\n\n"
            f"CÂU HỎI CỦA NGƯỜI DÙNG: {user_message}"
        )
    broad_rule = (
        "5. Câu này cần tổng hợp nhiều sự việc: được trả lời tối đa 200 từ, kể theo trình tự thời gian.\n"
        if _is_broad_question(user_message)
        else ""
    )
    shown_image_rule = (
        f"6. Người dùng đang hỏi về ảnh {self_pronoun} vừa đưa ra, theo thứ tự từ trên xuống:\n"
        + "".join(f'   ({i}) "{caption}"\n' for i, caption in enumerate(shown_images, 1))
        + '   "Ảnh này/ảnh trên/ảnh đầu" là ảnh (1); "ảnh dưới/ảnh cuối" là ảnh cuối cùng; "ảnh thứ n" là ảnh (n); '
        '"2 ảnh/cả hai/các ảnh này" là tất cả các ảnh trên. Chỉ trả lời bằng lời về đúng (những) ảnh đó, '
        "KHÔNG chèn lại ảnh và KHÔNG đưa ảnh khác.\n"
        if shown_images
        else ""
    )
    # Picture rules only for questions about pictures: told to always explain a picture, the model added pictures
    # (and words about them) to answers about anything else.
    picture_rule = (
        "4. Người dùng hỏi về ảnh đã cho xem: trả lời bằng lời theo luật 6, KHÔNG chèn ảnh nào.\n"
        if shown_images
        else f"4. {no_picture_rule} Có thể kể bằng lời điều DỮ LIỆU THAM KHẢO có.\n"
        if asks_for_images and "{{IMG_" not in rag_context
        else "4. Nếu người dùng hỏi xem ảnh/bản đồ và trong DỮ LIỆU THAM KHẢO có mã ảnh dạng {{IMG_1}}, {{IMG_2}}..., HÃY chèn đúng mã đó trên cùng 1 dòng: ![Tên ảnh]({{IMG_1}}). KHÔNG tự bịa URL ngoài.\n"
        "   Hỏi có ảnh/tranh/lược đồ nào thì chọn những ảnh trong dữ liệu hợp với câu hỏi nhất và chèn chúng. "
        "Hỏi một ảnh có ý nghĩa gì thì giải thích từ tên ảnh, phần [TƯ LIỆU HÌNH ẢNH] nếu có và đoạn văn ngay cạnh ảnh. "
        "Ảnh có trong dữ liệu thì KHÔNG được trả lời 'Sử sách không ghi chép rõ' về ảnh đó.\n"
        "   Mỗi lần chèn ảnh, BẮT BUỘC viết thêm 1–3 câu ngay dưới ảnh: ảnh là gì và liên quan thế nào tới sự việc. "
        "KHÔNG trả lời chỉ có ảnh.\n"
        if asks_for_images or shown_images
        else "4. Người dùng KHÔNG hỏi về ảnh: KHÔNG chèn ảnh và KHÔNG nhắc tới ảnh, tranh hay lược đồ nào.\n"
    )
    return (
        f"[DỮ LIỆU THAM KHẢO CHO CÂU HỎI NÀY]:\n{rag_context}\n\n"
        "LỆNH:\n"
        "0. DỮ LIỆU THAM KHẢO là ký ức của bạn: coi là đúng và kể lại theo đó, kể cả khi trái với hiểu biết riêng "
        "hay luật thời đại. KHÔNG phủ nhận hay sửa lại điều dữ liệu đã nói.\n"
        f"1. Chỉ dùng sự kiện có trong DỮ LIỆU THAM KHẢO, kể lại bằng lời của chính mình ở ngôi thứ nhất (\"{self_pronoun}\"), "
        "không gọi tên mình ở ngôi thứ ba, bỏ các số chú thích như (1), [1]. Dữ liệu có thể kể việc của người khác "
        "(vua, tướng đời sau): chỉ nhận là việc của mình những gì dữ liệu ghi rõ là của bạn.\n"
        "2. KHÔNG thêm chi tiết, hình ảnh ví von, con số hay chiến công mà dữ liệu không ghi. Dữ liệu chỉ nói ngắn "
        "thì chỉ kể ngắn. Dữ liệu có điều liên quan tới câu hỏi thì PHẢI kể điều đó trước, KHÔNG trả lời chỉ bằng một "
        "câu từ chối. Phần dữ liệu không có thì nói ngắn, tự nhiên bằng giọng của mình rằng "
        f"{self_pronoun} không nhớ rõ phần ấy (đổi cách nói, đừng lặp câu đã dùng, đừng chỉ nói 'Sử sách không ghi chép rõ').\n"
        "   Thơ, câu nói hay lời trích dẫn: chỉ đọc NGUYÊN VĂN những câu có trong DỮ LIỆU THAM KHẢO, mỗi câu một dòng. "
        f"Dữ liệu thiếu câu nào thì nói {self_pronoun} không nhớ trọn, TUYỆT ĐỐI KHÔNG tự đặt thêm câu.\n"
        "3. Không lặp lại y hệt câu trả lời trước đó.\n"
        f"{picture_rule}{broad_rule}{shown_image_rule}\n"
        f"CÂU HỎI CỦA NGƯỜI DÙNG: {user_message}"
    )


# Low enough that the character retells the documents instead of embellishing them, high enough to stay natural.
_REPLY_TEMPERATURE = 0.3
_SUGGESTION_CANDIDATES = 5
# Words every question shares, left out when telling whether two questions ask the same thing
_QUESTION_FILLER = {"ông", "ngài", "bà", "ta", "là", "gì", "nào", "có", "không", "của", "đã", "được", "và", "để", "thế",
                    "sao", "vì", "tại", "ai", "bao", "nhiêu", "như"}
_MAX_SUGGESTIONS = 3


async def _has_supporting_document(question: str, entity_ids: List[str]) -> bool | None:
    """True when a document chunk passes the reranker for this question, None when it could not be checked."""
    query_vector = await get_embedding_from_ollama(question)
    if not query_vector:
        return None
    try:
        response = await asyncio.to_thread(
            lambda: supabase.schema(settings.SUPABASE_SCHEMA).rpc(
                "match_history_chunks",
                {"query_embedding": query_vector, "match_limit": 5, "filter_entity_ids": entity_ids},
            ).execute()
        )
        texts = [chunk.get("content", "") for chunk in response.data or [] if chunk.get("content")]
        if not texts:
            return False

        auth = (settings.OLLAMA_USERNAME, settings.OLLAMA_PASSWORD) if settings.OLLAMA_USERNAME else None
        rerank_res = await ollama_client.post(
            _ollama_url("/api/rerank"),
            json={"query": question, "documents": texts},
            auth=auth,
        )
        rerank_res.raise_for_status()
        return bool(rerank_res.json().get("top_docs"))
    except Exception as e:
        logger.warning(f"Could not check a suggested question against the documents: {e}")
        return None


def _same_question(a: str, b: str) -> bool:
    """Most words of the shorter question appear in the other: "khởi nghĩa ở đâu, năm nào?" asked three ways."""
    wa = {w for w in re.findall(r"\w+", a.lower()) if w not in _QUESTION_FILLER}
    wb = {w for w in re.findall(r"\w+", b.lower()) if w not in _QUESTION_FILLER}
    if not wa or not wb:
        return False
    return len(wa & wb) >= 0.7 * min(len(wa), len(wb))


async def _generate_suggested_questions(
    character: CharacterData, rag_context: str, reply: str, entity_ids: List[str], asked_questions: List[str] | None = None
) -> tuple[List[str], int, int]:
    """
    Suggest questions the character can actually answer: the prompt asks for questions answered by the
    documents, then each candidate is checked against the documents and dropped when none supports it.
    Questions already asked in the conversation, and near copies of each other, are dropped too, or following
    the suggestions goes round in circles. Suggestions are optional, so failing to generate them must never
    fail the reply itself.
    """
    asked_questions = [q for q in (asked_questions or []) if q and q.strip()]
    prompt = build_suggestion_prompt(character, rag_context, reply, _SUGGESTION_CANDIDATES, asked_questions)
    try:
        sq_text, prompt_tokens, completion_tokens = await _call_llm(
            [{"role": "user", "content": prompt}], expect_json=False
        )
    except Exception as e:
        logger.warning(f"Failed to generate suggested questions: {e}")
        return [], 0, 0

    candidates = []
    for line in sq_text.strip().split("\n"):
        clean_line = re.sub(r"^[\-\*\•\—\–\+]\s*|^\d+[\.\)]\s*", "", line.strip()).strip()
        clean_line = clean_line.strip('"').strip("'")
        if (
            len(clean_line) > 5
            and not any(_same_question(clean_line, c) for c in candidates)
            and not any(_same_question(clean_line, q) for q in asked_questions)
        ):
            candidates.append(clean_line)
    candidates = candidates[:_SUGGESTION_CANDIDATES]

    # A candidate that could not be checked is kept: the documents were reachable for the reply itself.
    supported = await asyncio.gather(*[_has_supporting_document(q, entity_ids) for q in candidates])
    questions = [q for q, ok in zip(candidates, supported) if ok is not False]
    return questions[:_MAX_SUGGESTIONS], prompt_tokens, completion_tokens


# ── Public service functions ──────────────────────────────────────────────────

async def generate_reply(
    character: CharacterData,
    context: HistoricalContextData | None,
    user_message: str,
    message_history: List[MessageHistoryItem],
    skip_suggestions: bool = False,
) -> tuple[str, List[str], int, int, List[str]]:
    """
    Invoke the LLM in character-roleplay mode.

    Returns:
        (assistant_message, suggested_questions, prompt_tokens, completion_tokens, quotes_used)
    """
    # ── RAG Integration ──
    # Query both context documents and character documents
    entity_ids = [character.characterId]
    if context:
        entity_ids.append(context.contextId)
        
    if character.contexts:
        for ctx in character.contexts:
            if ctx.contextId not in entity_ids:
                entity_ids.append(ctx.contextId)
                
    if character.events:
        for evt in character.events:
            if evt.id and evt.id not in entity_ids:
                entity_ids.append(evt.id)
                
    rag_context = ""
    quotes_used = []
    user_message = await _with_diacritics(user_message)
    shown_images = _shown_images_asked_about(user_message, message_history)
    asks_for_images = _asks_for_images(user_message)
    rag_context, quotes_used = await retrieve_history_context(
        user_message, entity_ids, [url for _, url in shown_images], character.name,
        _previous_user_question(message_history),
    )
    # Only a question about pictures gets them; elsewhere they are left out, so none is shown by mistake
    # A question about pictures already shown is answered in words, so they cannot be shown again either
    prompt_rag_context = (
        rag_context if asks_for_images and not shown_images else _COMPLETE_MD_IMG_RE.sub("", rag_context)
    )
    compressed_rag_context, img_tag_map = _compress_rag_images(prompt_rag_context)
    
    system_prompt = build_chat_system_prompt(character, context)
    
    messages = [{"role": "system", "content": system_prompt}]
    
    # Inject conversation history
    for item in message_history:
        messages.append({"role": item.role, "content": _history_content(item.content)})
        
    # Inject RAG context vào câu hỏi cuối cùng để AI tập trung nhất
    final_user_content = _build_final_user_content(
        user_message,
        compressed_rag_context,
        character_pronouns(character)[0],
        [caption for caption, _ in shown_images],
        asks_for_images,
    )

    messages.append({"role": "user", "content": final_user_content})

    response_text, prompt_tokens, completion_tokens = await _call_llm(
        messages, expect_json=False, temperature=_REPLY_TEMPERATURE
    )
    response_text = _drop_repeated_lines(response_text)
    if not _keeps_han_text(user_message):
        response_text = _CJK_RE.sub("", response_text)
    response_text = _expand_and_clean_reply_images(response_text, img_tag_map)
    
    suggested_questions = []
    sq_pt = 0
    sq_ct = 0
    
    if not skip_suggestions:
        suggested_questions, sq_pt, sq_ct = await _generate_suggested_questions(
            character, rag_context, response_text, entity_ids, _asked_questions(message_history, user_message)
        )

    return response_text.strip(), suggested_questions, prompt_tokens + sq_pt, completion_tokens + sq_ct, quotes_used

async def generate_reply_stream(
    character: CharacterData,
    context: HistoricalContextData | None,
    user_message: str,
    message_history: List[MessageHistoryItem],
    skip_suggestions: bool = False,
):
    """
    Invoke the LLM in character-roleplay mode using streaming.
    Yields text chunks. The final yield is a dict containing metadata.
    """
    entity_ids = [character.characterId]
    if context:
        entity_ids.append(context.contextId)
        
    if character.contexts:
        for ctx in character.contexts:
            if ctx.contextId not in entity_ids:
                entity_ids.append(ctx.contextId)
                
    if character.events:
        for evt in character.events:
            if evt.id and evt.id not in entity_ids:
                entity_ids.append(evt.id)
                
    rag_context = ""
    quotes_used = []
    started_at = time.perf_counter()
    user_message = await _with_diacritics(user_message)
    shown_images = _shown_images_asked_about(user_message, message_history)
    asks_for_images = _asks_for_images(user_message)
    rag_context, quotes_used = await retrieve_history_context(
        user_message, entity_ids, [url for _, url in shown_images], character.name,
        _previous_user_question(message_history),
    )
    # Only a question about pictures gets them; elsewhere they are left out, so none is shown by mistake
    # A question about pictures already shown is answered in words, so they cannot be shown again either
    prompt_rag_context = (
        rag_context if asks_for_images and not shown_images else _COMPLETE_MD_IMG_RE.sub("", rag_context)
    )
    compressed_rag_context, img_tag_map = _compress_rag_images(prompt_rag_context)
    rag_seconds = time.perf_counter() - started_at
    
    system_prompt = build_chat_system_prompt(character, context)
    
    messages = [{"role": "system", "content": system_prompt}]
    for item in message_history:
        messages.append({"role": item.role, "content": _history_content(item.content)})
        
    # Inject RAG context vào câu hỏi cuối cùng để AI tập trung nhất
    final_user_content = _build_final_user_content(
        user_message,
        compressed_rag_context,
        character_pronouns(character)[0],
        [caption for caption, _ in shown_images],
        asks_for_images,
    )

    messages.append({"role": "user", "content": final_user_content})

    full_message = ""
    pending_buffer = ""
    prompt_tokens = 0
    completion_tokens = 0

    # Stream the message while buffering any in-progress ![...](...) or {{IMG_n}}
    stream_gen = _call_llm_stream(messages, temperature=_REPLY_TEMPERATURE)
    # The stream is read to the end even after a repeating model is cut off, so its token usage still arrives
    repeat_guard = _RepeatedLineGuard()
    keep_han = _keeps_han_text(user_message)
    async for chunk in stream_gen:
        if isinstance(chunk, dict):
            prompt_tokens = chunk.get("prompt_tokens", 0)
            completion_tokens = chunk.get("completion_tokens", 0)
        else:
            if not full_message and not pending_buffer:
                logger.info(f"Chat stream timing: rag={rag_seconds:.2f}s first_token={time.perf_counter() - started_at:.2f}s")
            chunk = repeat_guard.feed(chunk)
            if not keep_han:
                chunk = _CJK_RE.sub("", chunk)
            if not chunk:
                continue
            pending_buffer += chunk

            # Expand/validate any completed markdown images while keeping incomplete tails intact
            pending_buffer = _resolve_completed_md_images(pending_buffer, img_tag_map)
            hold_idx = _find_stream_hold_index(pending_buffer, has_images=bool(img_tag_map))

            if hold_idx > 0:
                emit_part = _wrap_bare_img_tags(pending_buffer[:hold_idx], img_tag_map)
                pending_buffer = pending_buffer[hold_idx:]
                if emit_part:
                    full_message += emit_part
                    yield emit_part
            elif hold_idx == -1:
                emit_part = _wrap_bare_img_tags(pending_buffer, img_tag_map)
                pending_buffer = ""
                if emit_part:
                    full_message += emit_part
                    yield emit_part

    tail = repeat_guard.finish()
    pending_buffer += tail if keep_han else _CJK_RE.sub("", tail)
    if repeat_guard.stopped:
        logger.warning("Streamed LLM reply kept repeating a line and was cut off.")
    if pending_buffer:
        flushed = _expand_and_clean_reply_images(
            pending_buffer, img_tag_map, strip_result=not bool(full_message)
        )
        if flushed:
            full_message += flushed
            yield flushed

    if _contains_cjk(full_message) and not any(_contains_cjk(m["content"]) for m in messages):
        logger.warning("Streamed LLM reply contains Chinese characters.")

    suggested_questions = []
    sq_pt = 0
    sq_ct = 0

    if not skip_suggestions:
        suggested_questions, sq_pt, sq_ct = await _generate_suggested_questions(
            character, rag_context, full_message, entity_ids, _asked_questions(message_history, user_message)
        )

    yield {
        "suggestedQuestions": suggested_questions,
        "promptTokens": prompt_tokens + sq_pt,
        "completionTokens": completion_tokens + sq_ct,
        "quotes_used": quotes_used
    }

async def generate_session_title(
    character: CharacterData,
    first_user_message: str,
    first_assistant_message: str,
) -> tuple[str, int, int]:
    """Generate a short session title from the first exchange. Returns (title, prompt_tokens, completion_tokens)"""
    system_prompt = build_title_system_prompt(character)
    
    json_instruction = "\n\nCHỈ TRẢ VỀ 1 CÂU TIÊU ĐỀ NGẮN GỌN DƯỚI 8 TỪ. KHÔNG GIẢI THÍCH."
    system_prompt += json_instruction
    
    conversation_snippet = (
        f"Người dùng: {first_user_message}\n"
        f"{character.name}: {first_assistant_message}"
    )
    
    messages = [
        {"role": "system", "content": system_prompt},
        {"role": "user", "content": conversation_snippet}
    ]

    response_text, prompt_tokens, completion_tokens = await _call_llm(messages, expect_json=False)
    
    title = response_text.strip().strip('"').strip("'")
    if title:
        return title, prompt_tokens, completion_tokens
    return "Cuộc trò chuyện mới", prompt_tokens, completion_tokens

async def process_document(request: ProcessDocumentRequest):
    """Process a document by chunking, embedding, and storing in Supabase."""
    # Delete old chunks for this doc_id to handle upserts properly
    try:
        supabase.schema(settings.SUPABASE_SCHEMA).table("vector_chunk").delete().eq("doc_id", request.doc_id).execute()
    except Exception as e:
        logger.error(f"Failed to delete old chunks for doc {request.doc_id}: {e}")

def _cosine_distance(vec1: List[float], vec2: List[float]) -> float:
    """Calculate cosine distance between two vectors: 1.0 - cosine_similarity."""
    if not vec1 or not vec2 or len(vec1) != len(vec2):
        return 1.0
    dot_product = sum(a * b for a, b in zip(vec1, vec2))
    norm_a = (sum(a * a for a in vec1)) ** 0.5
    norm_b = (sum(b * b for b in vec2)) ** 0.5
    if norm_a == 0 or norm_b == 0:
        return 1.0
    similarity = dot_product / (norm_a * norm_b)
    return 1.0 - max(-1.0, min(1.0, similarity))

async def _semantic_chunking(content: str, max_chunk_chars: int = 1200) -> List[str]:
    """
    Perform dynamic semantic boundary detection using sentence embeddings (BGE-M3).
    Breakpoints are calculated dynamically when the cosine distance between consecutive 
    sentence embeddings exceeds dynamic percentile variance thresholds.
    (Reference: Vietnamese History RAG Paper - Section 3.2).
    """
    if not content or not content.strip():
        return []

    import re
    raw_sentences = re.split(r'(?<=[.!?\n])\s+', content)
    sentences = _join_list_markers([s.strip() for s in raw_sentences if s and s.strip()])

    if not sentences:
        return [content]

    if len(sentences) <= 2 or len(content) <= 500:
        return [content]

    embeddings = await get_embeddings_batch(sentences)

    valid_sentences = []
    valid_embeddings = []
    for s, emb in zip(sentences, embeddings):
        if emb:
            valid_sentences.append(s)
            valid_embeddings.append(emb)

    if len(valid_sentences) <= 2:
        return [content]

    distances = []
    for i in range(len(valid_embeddings) - 1):
        dist = _cosine_distance(valid_embeddings[i], valid_embeddings[i + 1])
        distances.append(dist)

    if distances:
        sorted_dists = sorted(distances)
        pct_idx = int(len(sorted_dists) * 0.80)
        threshold = max(0.35, sorted_dists[min(pct_idx, len(sorted_dists) - 1)])
    else:
        threshold = 0.35

    # A heading ("Con cái", "Tưởng niệm") is far in meaning from both its neighbours, so the distance rule alone
    # stores it as a chunk of its own: retrieval then finds the heading and the model never sees the section.
    # So the text is first cut into sections at headings, the distance rule only splits inside a section,
    # and every part of a section starts with its heading.
    sections: List[tuple[str | None, List[int]]] = []
    for idx, sentence in enumerate(valid_sentences):
        if _is_heading(sentence):
            if sections and sections[-1][0] and not sections[-1][1]:
                # Consecutive headings ("Gia đình", "Con cái") lead the same section
                sections[-1] = (f"{sections[-1][0]} {sentence}", [])
            else:
                sections.append((sentence, []))
        else:
            if not sections:
                sections.append((None, []))
            sections[-1][1].append(idx)

    chunks = []
    for heading, body in sections:
        if not body:
            # A heading with nothing under it (end of the document) adds nothing on its own
            if chunks:
                chunks[-1] = f"{chunks[-1]} {heading}"
            else:
                chunks.append(heading)
            continue

        parts: List[List[int]] = []
        current = [body[0]]
        current_len = len(valid_sentences[body[0]])
        for idx in body[1:]:
            sentence = valid_sentences[idx]
            # Body indices are consecutive, so distances[idx - 1] is the gap to the previous sentence
            if current_len + len(sentence) > max_chunk_chars or (
                distances[idx - 1] >= threshold and current_len >= _MIN_CHUNK_CHARS
            ):
                parts.append(current)
                current = [idx]
                current_len = len(sentence)
            else:
                current.append(idx)
                current_len += len(sentence) + 1
        if parts and current_len < _MIN_CHUNK_CHARS:
            parts[-1].extend(current)
        else:
            parts.append(current)

        prefix = f"{heading} " if heading else ""
        chunks.extend(prefix + " ".join(valid_sentences[i] for i in part) for part in parts)

    return chunks


_MIN_CHUNK_CHARS = 200
_HEADING_MAX_CHARS = 80
# "1.", "## 2.", "1.2.", "II.", "a)": the sentence split cuts right after the dot of a numbered heading or list item
_LIST_MARKER_RE = re.compile(r"^(#{1,6}\s*)?(\d+(\.\d+)*|[IVXLC]+|[a-zA-Z])[.)]$")


def _join_list_markers(sentences: List[str]) -> List[str]:
    """Glue a bare list marker to the text after it, so "## 1." + "Bối cảnh" stays the heading "## 1. Bối cảnh"."""
    joined: List[str] = []
    marker = ""
    for sentence in sentences:
        if _LIST_MARKER_RE.match(sentence):
            marker = f"{marker} {sentence}".strip()
            continue
        joined.append(f"{marker} {sentence}" if marker else sentence)
        marker = ""
    if marker:
        joined.append(marker)
    return joined


def _is_heading(sentence: str) -> bool:
    """A short line that does not end like a sentence, e.g. "Con cái" or "Sự nghiệp quân sự"."""
    text = sentence.strip().lstrip("#").strip()
    return 0 < len(text) <= _HEADING_MAX_CHARS and not text.endswith((".", "!", "?", "…", ":", ";", ",", '"', "”", ")"))

async def process_document(request: ProcessDocumentRequest):
    """Process a document by semantic chunking, embedding, and storing in Supabase."""
    # Delete old chunks for this doc_id to handle upserts properly
    try:
        supabase.schema(settings.SUPABASE_SCHEMA).table("vector_chunk").delete().eq("doc_id", request.doc_id).execute()
    except Exception as e:
        logger.error(f"Failed to delete old chunks for doc {request.doc_id}: {e}")

    content = request.content
    chunks = await _semantic_chunking(content)
    
    # Batch-generate embeddings for all document chunks (much lower HTTP overhead than per-chunk calls)
    chunk_embeddings = await get_embeddings_batch(chunks)
    results = [(idx, text, chunk_embeddings[idx]) for idx, text in enumerate(chunks)]

    records = []
    for idx, chunk_text, embedding in results:
        if not embedding:
            logger.warning(f"Failed to generate embedding for chunk {idx} of document {request.doc_id}")
            continue
            
        records.append({
            "chunk_id": str(uuid.uuid4()),
            "doc_id": request.doc_id,
            "entity_id": request.entity_id,
            "content": chunk_text,
            "embedding": embedding,
            "sequence_number": idx + 1
        })

    # Embedding service (Ollama/GPU) down: fail so the Java backend retries instead of keeping a half-indexed doc.
    if len(records) < len(chunks):
        raise RuntimeError(
            f"Generated embeddings for {len(records)}/{len(chunks)} chunks of document {request.doc_id}"
        )

    if records:
        # Bulk insert in batches of 100 to avoid request size limits
        batch_size = 100
        for i in range(0, len(records), batch_size):
            batch = records[i:i + batch_size]
            try:
                supabase.schema(settings.SUPABASE_SCHEMA).table("vector_chunk").insert(batch).execute()
                logger.info(f"Inserted batch {i//batch_size + 1} ({len(batch)} chunks) for doc {request.doc_id}")
            except Exception as e:
                logger.error(f"Failed to insert batch {i//batch_size + 1} into Supabase: {e}")
                raise

async def delete_document(doc_id: str):
    """Delete all chunks for a document from Supabase."""
    try:
        supabase.schema(settings.SUPABASE_SCHEMA).table("vector_chunk").delete().eq("doc_id", doc_id).execute()
        logger.info(f"Successfully deleted chunks for doc {doc_id}")
    except Exception as e:
        logger.error(f"Failed to delete chunks for doc {doc_id}: {e}")
        raise


async def describe_historical_image(image_base64: str, caption: str = None) -> str:
    """
    Describe a historical image.
    """
    caption_info = caption if caption else "Không có chú thích"

    # Kiểm tra tính hợp lệ của chuỗi base64 (tránh gửi chuỗi rỗng gây 400 Bad Request cho Ollama)
    if not image_base64 or not isinstance(image_base64, str):
        fallback_name = caption or 'Ảnh tư liệu'
        return f"[TƯ LIỆU HÌNH ẢNH: {fallback_name}]\n- Chú giải tư liệu: {caption_info}\n[HẾT TƯ LIỆU HÌNH ẢNH]"

    # Clean base64 header if present (e.g., data:image/png;base64,...)
    mime_type = "image/jpeg"
    raw_b64 = image_base64.strip()
    if "," in raw_b64 and "base64" in raw_b64:
        header, raw_b64 = raw_b64.split(",", 1)
        if "image/png" in header:
            mime_type = "image/png"
        elif "image/webp" in header:
            mime_type = "image/webp"

    raw_b64 = "".join(raw_b64.split())
    if len(raw_b64) < 100:
        fallback_name = caption or 'Ảnh tư liệu'
        return f"[TƯ LIỆU HÌNH ẢNH: {fallback_name}]\n- Chú giải tư liệu: {caption_info}\n[HẾT TƯ LIỆU HÌNH ẢNH]"
    prompt_text = (
        "Bạn là chuyên gia thẩm định tư liệu lịch sử Việt Nam phục vụ giáo dục học tập. Nguyên tắc tối cao: TRUNG THỰC VỚI NGUYÊN BẢN & DỄ HIỂU CHO HỌC TẬP.\n"
        f"- Chú thích gốc trong tài liệu: {caption_info}\n\n"
        "Nhiệm vụ: Phân tích khách quan những gì TRỰC TIẾP NHÌN THẤY trên hình ảnh/lược đồ này theo cấu trúc Markdown sau:\n"
        "[TƯ LIỆU HÌNH ẢNH]\n"
        "- Phân loại: (Lược đồ tác chiến / Bản đồ chiến dịch / Ảnh tư liệu hiện trường / Chân dung nhân vật / Hiện vật di tích)\n"
        "- Nội dung chi tiết trên ảnh: (Ghi nhận rõ ràng các địa danh, cứ điểm, sông núi, hướng tiến công/phòng ngự, mốc thời gian, tên nhân vật. Nếu trên bản đồ có chữ tiếng Pháp/ngoại ngữ thì mở ngoặc dịch nghĩa tiếng Việt ngay bên cạnh; bỏ qua các thông số trắc địa in ấn ngoài lề không phục vụ bài học)\n"
        "- Chú giải khách quan: (Tóm tắt ngắn gọn 1-2 câu về sự kiện lịch sử được phản ánh trực tiếp trong hình)\n"
        "- Ghi chú thẩm định: (Nếu chi tiết nào mờ hoặc không có trong hình, ghi rõ: 'Chi tiết trên ảnh không thể hiện')\n"
        "[HẾT TƯ LIỆU HÌNH ẢNH]"
    )

    # 1. Thử gọi Google Gemini nếu cấu hình provider là google và có api_key
    if settings.VISION_PROVIDER.lower() == "google" and settings.GOOGLE_API_KEY:
        api_key = settings.GOOGLE_API_KEY
        url = f"https://generativelanguage.googleapis.com/v1beta/models/{settings.VISION_MODEL}:generateContent?key={api_key}"
        payload = {
            "contents": [
                {
                    "parts": [
                        {"text": prompt_text},
                        {
                            "inline_data": {
                                "mime_type": mime_type,
                                "data": raw_b64.strip()
                            }
                        }
                    ]
                }
            ],
            "generationConfig": {
                "temperature": 0.2,
                "maxOutputTokens": 1024
            }
        }
        try:
            res = await ollama_client.post(url, json=payload, timeout=45.0)
            res.raise_for_status()
            data = res.json()
            candidates = data.get("candidates", [])
            if candidates:
                parts = candidates[0].get("content", {}).get("parts", [])
                if parts:
                    return parts[0].get("text", "").strip()
            fallback_name = caption or 'Ảnh tư liệu'
            return f"[TƯ LIỆU HÌNH ẢNH: {fallback_name}]\n[HẾT TƯ LIỆU HÌNH ẢNH]"
        except Exception as e:
            logger.warning(f"Failed to describe image via Gemini ({e}), falling back to Ollama Vision...")

    # 2. Xử lý qua Ollama Vision (qwen2.5-vl hoặc VLM self-host trên server)
    model_name = "qwen2.5vl:7b" if "gemini" in settings.VISION_MODEL.lower() else settings.VISION_MODEL
    payload = {
        "model": model_name,
        "messages": [
            {
                "role": "user",
                "content": prompt_text,
                "images": [raw_b64.strip()]
            }
        ],
        "stream": False
    }
    vision_user = settings.VISION_OLLAMA_USERNAME if settings.VISION_OLLAMA_USERNAME else settings.OLLAMA_USERNAME
    vision_pass = settings.VISION_OLLAMA_PASSWORD if settings.VISION_OLLAMA_PASSWORD else settings.OLLAMA_PASSWORD
    auth = (vision_user, vision_pass) if vision_user else None
    try:
        res = await ollama_client.post(_vision_ollama_url("/api/chat"), json=payload, auth=auth, timeout=180.0)
        res.raise_for_status()
        data = res.json()
        content = data.get("message", {}).get("content", "")
        if content:
            return content.strip()
        fallback_name = caption or 'Ảnh tư liệu'
        return f"[TƯ LIỆU HÌNH ẢNH: {fallback_name}]\n[HẾT TƯ LIỆU HÌNH ẢNH]"
    except Exception as e:
        err_msg = f"{type(e).__name__}: {str(e)}" if str(e) else type(e).__name__
        logger.warning(f"Ollama Vision ({model_name}) error: {err_msg}. Preserving original document caption.")
        fallback_name = caption or 'Ảnh tư liệu'
        return f"[TƯ LIỆU HÌNH ẢNH: {fallback_name}]\n- Chú giải tư liệu: {caption_info}\n[HẾT TƯ LIỆU HÌNH ẢNH]"
