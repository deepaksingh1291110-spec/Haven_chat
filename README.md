# Haven Chat

A private, 100% offline AI chat app for Android (`arm64-v8a`, Android 8.0+). All inference, chat history, and long-term memory run locally on your device—no cloud servers or storage permissions required.

## Features

- **Dual On-Device Engines**:
  - **LiteRT-LM (`.litertlm`)**: GPU acceleration via OpenCL with automatic CPU fallback.
  - **llama.cpp (`.gguf`)**: Optimized `arm64-v8a` CPU inference.
- **Heavy Search (`deep_search_memory`)**:
  - Semantic memory retrieval for questions where simple keyword matching falls short (e.g., *"what database did I pick?"* matching *"I decided to use Room instead of Firebase"*).
  - **4-step on-device pipeline**: Unloads the chat model → embeds the query with **BGE-M3** (1024-dim vectors) to shortlist the top 50 candidates → scores them with a **reranker** model → returns the top 3 results and reloads the chat model.
  - Supports **Stop** mid-search and falls back gracefully to vector-only ranking if no reranker is configured.
- **Quick Memory Search (`search_memory`) & Auto-Memory**: Automatically extracts and stores key facts from conversations in a separate SQLite database (`memories.db`) with `secure_delete` enabled.
- **Privacy Controls**: Dedicated Privacy screen to inspect, edit, or permanently delete saved memories.
- **Chat Experience**: Jetpack Compose UI with streaming responses, thinking/reasoning view, Markdown and LaTeX math rendering, draft persistence, and scroll-up during streaming.
- **Model & Engine Settings**: Import `.gguf` and `.litertlm` models via Android's file picker, and tune backend mode (`Auto`, `GPU`, `CPU`), context length, CPU threads, and system prompts.

## Requirements

- **Device**: `arm64-v8a` Android phone or tablet
- **OS**: Android 8.0 (API 26) or higher
- **Models**: Local `.litertlm` or `.gguf` chat model (plus optional embedding and reranker `.gguf` models for Heavy Search)
