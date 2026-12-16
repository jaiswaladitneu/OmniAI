import { useState, useRef, useEffect } from "react";

import {
  Orbit,
  ArrowUp,
  Paperclip,
  Plus,
  Square,
  User,
  X,
} from "lucide-react";

import ReactMarkdown from "react-markdown";
import remarkGfm from "remark-gfm";

import type { Message } from "../../types/playground";

interface Props {
  messages: Message[];
  onSend: (content: string, files: File[]) => void;
  onClear: () => void;
  onStop: () => void;
  isLoading: boolean;
  error: string | null;
}

export default function ChatPanel({
  messages,
  onSend,
  onClear,
  onStop,
  isLoading,
  error,
}: Props) {
  const [input, setInput] = useState("");
  const [files, setFiles] = useState<File[]>([]);

  const fileInput = useRef<HTMLInputElement>(null);
  const bottomRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({
      behavior: "smooth",
    });
  }, [messages]);

  const handleSend = () => {
    if (isLoading) return;
    if (!input.trim()) return;

    onSend(input.trim(), files);

    setInput("");
    setFiles([]);
  };

  return (
    <section className="chat-panel">
      <div className="chat-header">
        <h3>Conversation</h3>

        <button
          className="secondary-button"
          disabled={isLoading}
          onClick={() => {
            onClear();
            setInput("");
            setFiles([]);
          }}
        >
          <Plus size={16} />
          New Chat
  
        </button>
      </div>

      <div className="chat-messages">
        {messages.length === 0 ? (
          <div className="chat-welcome">
            <div className="welcome-icon">
              <Orbit size={42} />
            </div>

            <h2>How can I help you?</h2>

            <p>
              Ask questions, analyze documents,
              or explore ideas with OmniAI.
            </p>

            <div className="suggestion-grid">
              {[
                "Summarize a document",
                "Explain a technical concept",
                "Analyze business data",
                "Compare two AI models",
              ].map((suggestion) => (
                <button
                  key={suggestion}
                  onClick={() => setInput(suggestion)}
                >
                  {suggestion}
                </button>
              ))}
            </div>
          </div>
        ) : 
          messages.map((message) => (
          <div
            key={message.id}
            className={`message ${message.role}`}
          >
            <div className="message-avatar">
              {message.role === "user" ? (
                <User size={18} />
              ) : (
                <Orbit size={18} />
              )}
            </div>

                        <div className="message-content">
              <strong>
                {message.role === "user"
                  ? "You"
                  : "OmniAI"}
              </strong>

              <ReactMarkdown
                remarkPlugins={[remarkGfm]}
              >
                {message.content}
              </ReactMarkdown>
            </div>
          </div>
        ))}

        {isLoading && (
          <div className="chat-loading">
            <span className="loading-spinner" />
            <span>Generating response...</span>
          </div>
        )}

        {error && (
          <div className="chat-error">
            {error}
          </div>
        )}

        <div ref={bottomRef} />
      </div>

      <div className="chat-composer">
        {files.length > 0 && (
          <div className="attached-files">
            {files.map((file, index) => (
              <div className="file-chip" key={index}>
                <span>{file.name}</span>

                <button
                  aria-label={`Remove ${file.name}`}
                  onClick={() =>
                    setFiles((previous) =>
                      previous.filter(
                        (_, i) => i !== index
                      )
                    )
                  }
                >
                  <X size={14} />
                </button>
              </div>
            ))}
          </div>
        )}

        <textarea
          placeholder="Ask OmniAI anything..."
          aria-label="Chat message"
          value={input}
          onChange={(e) => setInput(e.target.value)}
          onKeyDown={(e) => {
            if (
              e.key === "Enter" &&
              !e.shiftKey &&
              !e.nativeEvent.isComposing
            ) {
              e.preventDefault();
              handleSend();
            }
          }}
          rows={3}
        />

        <div className="composer-actions">
          <input
            type="file"
            ref={fileInput}
            hidden
            multiple
            accept=".pdf,.txt,.csv,.docx,.xlsx"
            onChange={(e) => {
              setFiles((previous) => [
                ...previous,
                ...Array.from(e.target.files ?? []),
              ]);

              e.target.value = "";
            }}
          />

          <button
            className="icon-button"
            title="Attach files"
            aria-label="Attach files"
            onClick={() => fileInput.current?.click()}
          >
            <Paperclip size={18} />
          </button>

          <span className="composer-hint">
            Shift + Enter for a new line
          </span>

          {isLoading ? (
            <button
              className="send-button"
              aria-label="Stop generation"
              title="Stop generation"
              onClick={onStop}
            >
              <Square size={16} fill="currentColor" />
            </button>
          ) : (
            <button
              className="send-button"
              aria-label="Send message"
              disabled={!input.trim()}
              onClick={handleSend}
            >
              <ArrowUp size={20} />
            </button>
          )}
        </div>
      </div>
    </section>
  );
}