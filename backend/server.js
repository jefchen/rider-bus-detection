/**
 * Bus Rider Detection — Backend API (Node.js / Express)
 * Receives enter/exit events from mobile apps and manages ride sessions.
 */

const express = require('express');
const app = express();
app.use(express.json());

const PORT = process.env.PORT || 3000;

// In-memory store (replace with DB in production)
const rideSessions = new Map(); // userId -> session

/**
 * POST /v1/ride-events
 * Payload: { bus_id, event, timestamp, confidence, user_id? }
 */
app.post('/v1/ride-events', (req, res) => {
  const { bus_id, event, timestamp, confidence, user_id = 'anonymous' } = req.body;

  if (!bus_id || !event || !timestamp) {
    return res.status(400).json({ error: 'Missing required fields: bus_id, event, timestamp' });
  }

  if (!['enter', 'exit'].includes(event)) {
    return res.status(400).json({ error: 'event must be "enter" or "exit"' });
  }

  console.log(`[${new Date().toISOString()}] Event: ${event} | Bus: ${bus_id} | User: ${user_id} | Confidence: ${confidence}`);

  if (event === 'enter') {
    rideSessions.set(user_id, {
      user_id,
      bus_id,
      entered_at: timestamp,
      confidence,
      status: 'active',
    });
    return res.status(201).json({ status: 'session_created', session: rideSessions.get(user_id) });
  }

  if (event === 'exit') {
    const session = rideSessions.get(user_id);
    if (session && session.bus_id === bus_id) {
      session.exited_at = timestamp;
      session.status = 'completed';
      rideSessions.set(user_id, session);
      return res.status(200).json({ status: 'session_completed', session });
    }
    return res.status(200).json({ status: 'no_active_session' });
  }
});

/**
 * GET /v1/sessions
 * Returns all ride sessions (for debugging/analytics)
 */
app.get('/v1/sessions', (req, res) => {
  res.json({ sessions: Array.from(rideSessions.values()) });
});

/** GET /health */
app.get('/health', (req, res) => res.json({ status: 'ok', timestamp: new Date().toISOString() }));

app.listen(PORT, () => {
  console.log(`Bus Rider Detection API running on port ${PORT}`);
});
