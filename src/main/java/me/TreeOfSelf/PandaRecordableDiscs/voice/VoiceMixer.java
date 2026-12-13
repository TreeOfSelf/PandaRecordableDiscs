package me.TreeOfSelf.PandaRecordableDiscs.voice;

import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.opus.OpusDecoder;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import me.TreeOfSelf.PandaRecordableDiscs.Recording;

import java.util.ArrayList;
import java.util.List;

// Turns every speaker down to how loud they were at the recorder and adds them up into one track, like a microphone
class VoiceMixer {
    private static final int FRAME_MS = 20;
    private static final int FRAME_SAMPLES = 960;
    // A longer pause ends a stretch of talking
    static final int GAP_MS = 200;
    // Frames arrive unevenly: keep them back to back unless they drift this far from when they arrived
    private static final int MAX_DRIFT_MS = 100;

    private static class Speaker {
        final List<VoiceBridge.Heard> frames;
        final OpusDecoder decoder;
        int next;
        // Which 20 ms of the recording the next frame fills
        int slot;
        float gain;

        Speaker(List<VoiceBridge.Heard> frames, OpusDecoder decoder) {
            this.frames = frames;
            this.decoder = decoder;
            this.slot = frames.getFirst().ms() / FRAME_MS;
            this.gain = frames.getFirst().gain();
        }

        boolean done() {
            return next >= frames.size();
        }

        void addTo(float[] mix) {
            VoiceBridge.Heard frame = frames.get(next++);
            short[] samples = decoder.decode(frame.opus());
            int count = samples == null ? 0 : Math.min(samples.length, FRAME_SAMPLES);
            for (int i = 0; i < count; i++) {
                // Slide from the last loudness to this one, so walking doesn't click
                mix[i] += samples[i] * (gain + (frame.gain() - gain) * i / FRAME_SAMPLES);
            }
            gain = frame.gain();
            if (done()) {
                return;
            }
            VoiceBridge.Heard following = frames.get(next);
            slot++;
            boolean paused = following.ms() - frame.ms() > GAP_MS;
            if (paused) {
                decoder.resetState();
                gain = following.gain();
            }
            if (paused || Math.abs(following.ms() - slot * FRAME_MS) > MAX_DRIFT_MS) {
                slot = Math.max(slot, following.ms() / FRAME_MS);
            }
        }
    }

    static List<Recording.VoiceFrame> mix(VoicechatApi api, List<List<VoiceBridge.Heard>> voices) {
        List<Recording.VoiceFrame> track = new ArrayList<>();
        List<Speaker> speakers = new ArrayList<>();
        OpusEncoder encoder = api.createEncoder();
        try {
            for (List<VoiceBridge.Heard> frames : voices) {
                speakers.add(new Speaker(frames, api.createDecoder()));
            }
            float[] mix = new float[FRAME_SAMPLES];
            short[] samples = new short[FRAME_SAMPLES];
            int last = Integer.MIN_VALUE;
            while (true) {
                int slot = Integer.MAX_VALUE;
                for (Speaker speaker : speakers) {
                    if (!speaker.done()) {
                        slot = Math.min(slot, speaker.slot);
                    }
                }
                if (slot == Integer.MAX_VALUE) {
                    return track;
                }
                java.util.Arrays.fill(mix, 0);
                for (Speaker speaker : speakers) {
                    if (!speaker.done() && speaker.slot == slot) {
                        speaker.addTo(mix);
                    }
                }
                for (int i = 0; i < FRAME_SAMPLES; i++) {
                    samples[i] = (short) Math.clamp(Math.round(mix[i]), Short.MIN_VALUE, Short.MAX_VALUE);
                }
                if (last != Integer.MIN_VALUE && (slot - last) * FRAME_MS > GAP_MS) {
                    encoder.resetState();
                }
                last = slot;
                track.add(new Recording.VoiceFrame(slot * FRAME_MS, encoder.encode(samples)));
            }
        } finally {
            encoder.close();
            speakers.forEach(speaker -> speaker.decoder.close());
        }
    }
}
