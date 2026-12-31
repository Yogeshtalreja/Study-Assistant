# Study Assistant

Ask questions about your own notes, PDFs and images, and get answers with sources. The AI models run locally.

## Demo

UI demo with sample data and simulated responses:

https://github.com/user-attachments/assets/dd17096f-c4d4-4afe-a366-8a1e965d41dd

## Features
- Login, with separate data for each user
- Upload text, PDF and image files (OCR with Tesseract)
- Chat with all files or only the selected ones
- Semantic search with MongoDB Vector Search
- Streamed answers from a local LLM, with sources
- Follow-up questions using chat history
- File summaries and quiz cards

## Tech stack
React (Vite), Spring Boot, Spring Security, Spring AI, MongoDB, Ollama

## How it works
1. Text is extracted and split into overlapping chunks
2. Each chunk is embedded and stored in MongoDB
3. A follow-up question is rewritten into a standalone one
4. The closest chunks of the current user are found and weak matches are dropped
5. The LLM answers from those chunks

## Run locally
Needs Docker, Java 21+, Node, Ollama and Tesseract.

```bash
docker compose up -d
ollama pull nomic-embed-text
ollama pull llama3.2
```

Create the vector index (once):

```bash
docker exec -i study-mongo mongosh study --eval 'db.createCollection("chunks"); db.chunks.createSearchIndex("vector_index","vectorSearch",{fields:[{type:"vector",path:"embedding",numDimensions:768,similarity:"cosine"},{type:"filter",path:"owner"},{type:"filter",path:"documentId"}]})'
```

Set `ocr.tesseract` in `assistant/src/main/resources/application.properties` to your Tesseract path.

Start the backend and the frontend in separate terminals:

```bash
cd assistant && ./mvnw spring-boot:run
```

```bash
cd study-ui && npm install && npm run dev
```

Open http://localhost:5173
