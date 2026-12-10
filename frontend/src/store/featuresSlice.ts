import { createAsyncThunk, createSlice } from '@reduxjs/toolkit';
import { api } from '../api/client';

/**
 * Optionale Bereiche dieser Installation (GET /api/public/features).
 * bbbEnabled kommt aus der Umgebungsvariable BBB_ON des Servers: Nur dann gibt
 * es den Bots-Reiter samt Bot-Vorlagen, Bot-Einstellungen und Bot-API-Doku.
 */
interface FeaturesState {
  bbbEnabled: boolean;
  /** Admin hat die E-Mail-Benachrichtigung eingeschaltet (notify.enabled). */
  mailNotifications: boolean;
  /** Nutzer dürfen ein eigenes Webhook-Ziel eintragen (webhook.enabled und webhook.userTargets). */
  webhookNotifications: boolean;
  loaded: boolean;
}

interface FeaturesView {
  bbbEnabled: boolean;
  mailNotifications?: boolean;
  webhookNotifications?: boolean;
}

const initialState: FeaturesState = {
  bbbEnabled: false,
  mailNotifications: false,
  webhookNotifications: false,
  loaded: false,
};

export const fetchFeatures = createAsyncThunk<FeaturesView>('features/fetch', async () =>
  api<FeaturesView>('/api/public/features'),
);

const featuresSlice = createSlice({
  name: 'features',
  initialState,
  reducers: {},
  extraReducers: (builder) => {
    builder
      .addCase(fetchFeatures.fulfilled, (state, action) => {
        state.bbbEnabled = action.payload.bbbEnabled;
        state.mailNotifications = action.payload.mailNotifications ?? false;
        state.webhookNotifications = action.payload.webhookNotifications ?? false;
        state.loaded = true;
      })
      // Nicht erreichbar: lieber ohne BBB-Bereiche weiter als gar nicht.
      .addCase(fetchFeatures.rejected, (state) => {
        state.bbbEnabled = false;
        state.loaded = true;
      });
  },
});

export default featuresSlice.reducer;
