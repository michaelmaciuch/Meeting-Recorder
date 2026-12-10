package bbbbot.media;

import bbbbot.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Pausen im Bot-Video: dieselben Stellen wie in der Tonspur werden herausgeschnitten. */
class MuxPauseCutTest {

    @Test
    void ausschnitteOhnePausen() {
        // Vorlauf 2 s, Pausen 5-8 s und 10-12 s
        List<long[]> keep = FfmpegService.keepRanges(2_000, List.of(new long[]{10_000, 12_000}, new long[]{5_000, 8_000}));
        assertThat(keep).hasSize(3);
        assertThat(keep.get(0)).containsExactly(2_000, 5_000);
        assertThat(keep.get(1)).containsExactly(8_000, 10_000);
        assertThat(keep.get(2)).containsExactly(12_000, -1);
    }

    @Test
    void pausenVorDemAufnahmestartZaehlenNicht() {
        assertThat(FfmpegService.keepRanges(5_000, List.of(new long[]{1_000, 3_000})))
                .singleElement().satisfies(k -> assertThat(k).containsExactly(5_000, -1));
        // Pause, die ueber den Start reicht, verschiebt den Anfang
        assertThat(FfmpegService.keepRanges(5_000, List.of(new long[]{4_000, 7_000})))
                .singleElement().satisfies(k -> assertThat(k).containsExactly(7_000, -1));
        assertThat(FfmpegService.keepRanges(0, List.of())).singleElement()
                .satisfies(k -> assertThat(k).containsExactly(0, -1));
    }

    @Test
    void filterSchneidetUndHaengtAn() {
        String f = FfmpegService.keepFilter(List.of(new long[]{1_000, 4_000}, new long[]{6_000, -1}));
        assertThat(f).isEqualTo("[0:v]setpts=PTS-STARTPTS,split=2[s0][s1];"
                + "[s0]trim=start=1.000:end=4.000,setpts=PTS-STARTPTS[v0];"
                + "[s1]trim=start=6.000,setpts=PTS-STARTPTS[v1];"
                + "[v0][v1]concat=n=2:v=1:a=0[vout]");
    }

    /** Mit echtem ffmpeg: 12 s Video, Vorlauf 1 s, Pause 4-7 s -> 8 s Ergebnis. */
    @Test
    void echterSchnittMitFfmpeg(@TempDir Path dir) throws Exception {
        assumeTrue(available("ffmpeg") && available("ffprobe"), "ffmpeg nicht installiert");
        Path video = dir.resolve("ctx.webm");
        Process gen = new ProcessBuilder("ffmpeg", "-y", "-f", "lavfi", "-i", "testsrc=size=320x240:rate=10:duration=12",
                "-c:v", "libvpx", "-b:v", "200k", video.toString()).redirectErrorStream(true).start();
        gen.getInputStream().readAllBytes();
        assumeTrue(gen.waitFor() == 0 && Files.exists(video), "Testvideo konnte nicht erzeugt werden");

        FfmpegService ffmpeg = new FfmpegService(new AppProperties());
        Path out = dir.resolve("meeting.mp4");
        FfmpegService.MuxResult r = ffmpeg.muxToMp4(List.of(video), List.of(), out, 1_000,
                List.of(new long[]{4_000, 7_000}));
        assertThat(r.success()).as(r.error()).isTrue();

        Process probe = new ProcessBuilder("ffprobe", "-v", "error", "-show_entries", "format=duration",
                "-of", "csv=p=0", out.toString()).start();
        double duration = Double.parseDouble(new String(probe.getInputStream().readAllBytes()).trim());
        probe.waitFor();
        assertThat(duration).isCloseTo(8.0, within(0.3));
    }

    private static boolean available(String tool) {
        try {
            Process p = new ProcessBuilder(tool, "-version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }
}
