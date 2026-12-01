import math
import random
import threading
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, Tuple, Optional, List, TYPE_CHECKING, Iterator

from cm.models import Snippet

if TYPE_CHECKING:
    from sentence_transformers import SentenceTransformer
    from transformers import BertTokenizerFast
    import numpy as np
    from cm.opensearch import CmOpenSearch


@dataclass(frozen=True)
class Embedding:
    """
    Represents a normalized embedding vector.
    """
    value: "np.ndarray"

    def to_list(self) -> list[float]:
        return self.value.tolist()

    def similarity(self, other: "Embedding") -> float:
        """
        Calculates the similarity between two embeddings using the dot product.

        Since the embeddings are normalized, the dot product is equivalent to the cosine similarity.

        Args:
            other: The other Embedding object to compare with.

        Returns:
            The similarity score as a float.
        """
        import numpy as np
        return float(np.dot(self.value, other.value))

    @classmethod
    def from_list(cls, emb_list: List[float]):
        import numpy as np
        return cls(np.array(emb_list))

    @classmethod
    def centroid_from_array(cls, embeddings: "np.ndarray | list[Embedding]"):
        """
        Calculates the centroid of an array of embeddings.

        If there are multiple embeddings, it computes their sum and normalizes it to create a centroid vector.
        If there is only one embedding, it is returned as is.

        Args:
            embeddings: A numpy array of embeddings.

        Returns:
            An Embedding object representing the centroid.
        """
        import numpy as np
        if isinstance(embeddings, list):
            embeddings = np.array([x.value for x in embeddings if isinstance(x, Embedding)])
        # If there is only one embedding (either as a 1D array or a 2D array with one row), return it directly.
        if embeddings.ndim == 1:
            return cls(embeddings)
        if embeddings.ndim == 2 and len(embeddings) == 1:
            return cls(embeddings[0])
        # Calculate the sum of all embedding vectors.
        sum_vector: np.ndarray = np.sum(embeddings, axis=0)
        # Calculate the L2 norm of the sum vector.
        norm: np.float32 = np.linalg.norm(sum_vector)
        # Normalize the sum vector to get the centroid.
        return cls(sum_vector / norm)


class EmbeddingModel:
    """
    Handles the creation of normalized embeddings from text.

    This class manages long texts that exceed the model's maximum token limit by splitting them into overlapping chunks.
    It ensures that words are not split in the middle. If a text is split into multiple chunks,
    the final embedding is calculated as the centroid of the embeddings of all chunks.
    """
    _model: "SentenceTransformer"
    _tokenizer: "BertTokenizerFast"
    _chunks_overlap_ratio = 0.15
    _token_white_char = chr(9601)
    _chunk_size: int
    _chunk_overlap: int
    _lock: threading.Lock

    def __init__(self, model_name: str, model_dir: str | Path | None = None):
        """Load a local model, or download and save it when its directory is empty."""
        from sentence_transformers import SentenceTransformer
        model_path = Path(model_dir) if model_dir is not None else Path(__file__).resolve().parent.parent / "emb-model"
        model_path.mkdir(parents=True, exist_ok=True)
        if any(model_path.iterdir()):
            # Existing model files take precedence over the requested model name.
            self._model = SentenceTransformer(str(model_path), local_files_only=True, tokenizer_kwargs={"fix_mistral_regex": False})
        else:
            self._model = SentenceTransformer(model_name)
            self._model.save_pretrained(str(model_path))
        # Load the tokenizer associated with the model.
        self._tokenizer = self._model.tokenizer
        # Set the maximum sequence length (chunk size) from the model's configuration.
        self._chunk_size = self._model.max_seq_length
        # Calculate the number of tokens for chunk overlap.
        self._chunk_overlap = int(self._chunk_size * self._chunks_overlap_ratio)
        self._lock = threading.Lock()

    def split_to_chunks(self, text: str) -> List[str]:
        """
        Splits a text into chunks that do not exceed the model's maximum token limit.

        Chunks are created with an overlap of 15% of the max token limit.
        This method avoids splitting words in half and handles very long words.

        Args:
            text: The text to be split.

        Returns:
            A list of text chunks.
        """
        # Tokenize the input text.
        with self._lock:
            tokens = self._tokenizer.tokenize(text, verbose=False)
        words: List[List[str]] = []
        chunk_len = 0
        chunk: List[List[str]] = []
        chunks: List[List[List[str]]] = []

        # Group tokens into words. Tokens starting with a special character represent the start of a new word.
        for token in tokens:
            if token.startswith(self._token_white_char):
                words.append([])
            if words:
                words[-1].append(token)

        # Iterate through words to create chunks.
        for word in words:
            word_len = len(word)
            # If adding the next word exceeds the chunk size, finalize the current chunk.
            if (chunk_len + word_len) > self._chunk_size:
                if chunk_len > 0:
                    chunks.append(chunk)
                chunk = []
                chunk_len = 0
                # Create an overlap by adding words from the end of the previous chunk to the new one.
                if chunks:
                    for past_word in reversed(chunks[-1]):
                        past_word_len = len(past_word)
                        if (past_word_len + chunk_len) > self._chunk_overlap or \
                                (past_word_len + chunk_len + word_len) > self._chunk_size:
                            break
                        else:
                            chunk.append(past_word)
                            chunk_len += len(past_word)
                    chunk.reverse()
            # Add the word to the current chunk if it fits.
            if (chunk_len + word_len) <= self._chunk_size:
                chunk.append(word)
                chunk_len += word_len
        # Add the last remaining chunk.
        if chunk_len > 0:
            chunks.append(chunk)

        # Convert the token chunks back into strings.
        final_sentences = []
        for chunk in chunks:
            chunk_tokens = [token for word in chunk for token in word]
            with self._lock:
                chunk_str = self._tokenizer.convert_tokens_to_string(chunk_tokens)
            final_sentences.append(chunk_str)
        return final_sentences

    def encode_chunks(self, *chunks: str) -> List[Optional[Embedding]]:
        chunks_list = []
        for chunk in chunks:
            chunk = chunk.strip()
            if chunk:
                chunks_list.append(chunk)
            else:
                chunks_list.append(None)
        with self._lock:
            embeddings = self._model.encode(sentences=[chunk for chunk in chunks_list if chunk],
                                            normalize_embeddings=True, show_progress_bar=False)
        result: list[Optional[Embedding]] = []
        pointer = 0
        for chunk in chunks_list:
            if chunk:
                result.append(Embedding(embeddings[pointer]))
                pointer += 1
            else:
                result.append(None)
        return result

    def encode(self, *texts: str) -> List[Optional[Embedding]]:
        """
        Encodes one or more texts into normalized embeddings.

        For each text, it first splits it into chunks if necessary. It then generates an embedding for each chunk
        and computes a final embedding by taking the centroid of all chunk embeddings.

        Args:
            *texts: A variable number of texts to encode.

        Returns:
            A list of Embedding objects, one for each input text. Returns None for empty texts.
        """
        texts_chunks: List[Optional[List[str]]] = []
        # Process each text individually.
        for text in texts:
            text = text.strip()
            # Handle empty or whitespace-only texts.
            if not text:
                texts_chunks.append(None)
                continue
            # Split the text into chunks.
            chunks = self.split_to_chunks(text)
            if chunks:
                texts_chunks.append(chunks)
            else:
                texts_chunks.append(None)

        # Create a flat list of all chunks to be vectorized in a single batch.
        chunks_to_vectorize = [x for chunks in texts_chunks if chunks for x in chunks]
        if chunks_to_vectorize:
            # Encode all chunks at once for efficiency and get normalized embeddings.
            with self._lock:
                embeddings = self._model.encode(sentences=chunks_to_vectorize, normalize_embeddings=True, show_progress_bar=False)
            result: List[Optional[Embedding]] = []
            pointer = 0
            # Reconstruct the embeddings for each original text.
            for chunks in texts_chunks:
                if chunks:
                    # For multi-chunk texts, calculate the centroid of their embeddings.
                    num_chunks = len(chunks)
                    result.append(Embedding.centroid_from_array(embeddings[pointer:pointer + num_chunks]))
                    pointer += num_chunks
                else:
                    # If a text had no chunks, append None.
                    result.append(None)
            return result
        # Return a list of Nones if no texts could be processed.
        return [None for _ in range(len(texts))]


class EmbeddingFetcher:
    _os: "CmOpenSearch"
    _embedding_model: EmbeddingModel

    def __init__(self, os: "CmOpenSearch", embedding_model: EmbeddingModel):
        self._os = os
        self._embedding_model = embedding_model

    def get_or_create(self, snippets: Iterator[str]) -> Dict[str, Embedding]:
        unique_snippets = list(dict.fromkeys(
            Snippet(snippet) for snippet in snippets if snippet.strip()
        ))
        if not unique_snippets:
            return {}

        embeddings: Dict[str, Embedding] = {}
        missing_snippets = dict.fromkeys(unique_snippets)
        for snippet, embedding in self._os.get_embeddings_by_snippets(unique_snippets):
            embeddings[snippet.text] = embedding
            missing_snippets.pop(snippet, None)

        snippets_to_encode = list(missing_snippets)
        if snippets_to_encode:
            encoded = self._embedding_model.encode(*(snippet.text for snippet in snippets_to_encode))
            embeddings.update(
                (snippet.text, embedding)
                for snippet, embedding in zip(snippets_to_encode, encoded)
                if embedding is not None
            )

        return embeddings


class BagOfEmbeddings:
    _embeddings: Dict[str, Embedding]

    def __init__(self):
        self._embeddings = {}

    def add(self, *texts: Tuple[str, Embedding]) -> None:
        for text, embedding in texts:
            self._embeddings[text] = embedding

    def get(self, text: str) -> Optional[Embedding]:
        return self._embeddings.get(text)


class EmbeddingsPumper:
    bag_of_embeddings: BagOfEmbeddings
    _os: "CmOpenSearch"
    _embedding_model: EmbeddingModel

    def __init__(self, bag_of_embeddings: BagOfEmbeddings, os: "CmOpenSearch", embedding_model: EmbeddingModel):
        self.bag_of_embeddings = bag_of_embeddings
        self._os = os
        self._embedding_model = embedding_model

    def fit_embeddings_with_snippets(self, snippets: Iterator[str]):
        embeddings = EmbeddingFetcher(self._os, self._embedding_model).get_or_create(
            snippet for snippet in snippets if self.bag_of_embeddings.get(snippet) is None
        )
        self.bag_of_embeddings.add(*embeddings.items())


def doc_to_embeddings(text: str, limit: int, max_window_size: int, window_overlap: float,
                      embedding_model: EmbeddingModel) -> list[Embedding]:
    chunks = embedding_model.split_to_chunks(text)
    chunks_size = len(chunks)
    res: list[Optional[Embedding]] = []
    if chunks_size <= limit:
        res = embedding_model.encode_chunks(*chunks)
    else:
        optimal_window_size = math.ceil(chunks_size / (1 + (limit - 1) * (1 - window_overlap)))
        if optimal_window_size <= max_window_size:
            embeddings = embedding_model.encode_chunks(*chunks)
            # Ensure step_size is at least 1 to avoid ValueError in range
            step_size = max(1, int(optimal_window_size - (optimal_window_size * window_overlap)))
            for i in range(0, chunks_size, step_size):
                if len(res) >= limit:
                    break
                embeddings_group: list[Embedding] = []
                for j in range(i, min(i + optimal_window_size, chunks_size)):
                    if embeddings[j]:
                        embeddings_group.append(embeddings[j])
                if embeddings_group:
                    res.append(Embedding.centroid_from_array(embeddings_group))
        else:
            bounding_steps = math.floor((max_window_size - 1) / 2)
            ranges: list[range] = []
            for i in range(0, limit):
                pivot = random.randint(0, chunks_size - 1)
                lower_bound = pivot - bounding_steps
                upper_bound = pivot + bounding_steps
                lower_bound -= max(0, upper_bound - (chunks_size - 1))
                upper_bound += max(0, -1 * lower_bound)
                lower_bound = max(0, lower_bound)
                upper_bound = min(chunks_size - 1, upper_bound)
                ranges.append(range(lower_bound, upper_bound + 1))
            embeddings_map: dict[int, Optional[Embedding]] = {x: None for _range in ranges for x in _range}
            embeddings = embedding_model.encode_chunks(*[chunks[x] for x in embeddings_map.keys()])
            for i, x in enumerate(embeddings_map):
                embeddings_map[x] = embeddings[i]
            for _range in ranges:
                window_embeddings = [embeddings_map[j] for j in _range if embeddings_map[j]]
                if window_embeddings:
                    centroid = Embedding.centroid_from_array(window_embeddings)
                    res.append(centroid)
    return [x for x in res if x]
