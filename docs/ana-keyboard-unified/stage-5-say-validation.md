# Say validation on Android

The CI speech fixture scripts recognition callbacks and cannot score microphone accuracy. Use the same supported physical phone, microphone position and speech-provider configuration for baseline 0.21.5 and the candidate. Validate in a test editor with synthetic contacts and numbers. Use only consented or licensed audio and never log private recordings or transcripts.

- Play or read the same held-out sentences in Indian English, German and Hindi for each build. Include names, numbers, a question, a pause and a rapid ending. Record word error rate per language, names and numbers preserved, punctuation and time from Stop to final text. Separately log partials or failures; never count a partial as a completed transcript.
- Check normal Stop, Stop before the recognizer is ready, silence, microphone permission denied, keyboard hidden and switching fields while waiting for the result. Check that the final words survive Stop and that nothing appears in the wrong field.
- Download the provider's offline model with explicit consent. Enable airplane mode, verify Wi-Fi is off, check that the correct installed language is selected, and repeat capture and punctuation checks. Repeat with a missing model to verify a clear error and no online fallback.
- Where the Say entry point owns a saved recording, verify that a transcription failure leaves the audio available for retry. The keyboard's system recognizer callbacks alone do not provide a saved recording.

Record the phone model, Android version, provider, per-language baseline and candidate scores, and any failures in the branch checkpoint. The requested substantial improvement must be supported by this comparison before release. A supported physical phone is not attached to the current workspace.
