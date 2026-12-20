export interface ChatMessage {
  id: string;
  role: 'user' | 'bot';
  content: string;
  /** true tant que la reponse arrive en streaming. */
  streaming?: boolean;
  error?: boolean;
  timestamp: string;
}
