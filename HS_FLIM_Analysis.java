import ij.IJ;
import ij.ImagePlus;
import ij.ImageStack;
import ij.WindowManager;
import ij.gui.GenericDialog;
import ij.plugin.PlugIn;
import ij.process.FloatProcessor;
import ij.process.ImageProcessor;

/**
 * HS-FLIM Analysis, version 1.0 RC3 (public-release candidate).
 * Combines the donor-only processing and the complete HS calculation from
 * Chromatin_compaction_intr. Original input images are never modified.
 *
 * The term "donor only" describes the FLIM analysis; both intensity channels
 * are still required to reproduce the original A/D ratio output.
 */
public class HS_FLIM_Analysis implements PlugIn {
    private static final String[] MODES = {"Donor only", "Donor / Acceptor (HS method)"};
    private static final String[] FORMATS = {"Phase / Modulation", "Phasor G / S", "FastFLIM mean lifetime"};
    private static final String TITLE = "HS-FLIM Analysis v1.0 RC3";

    public void run(String arg) {
        int[] ids = WindowManager.getIDList();
        if (ids == null || ids.length < 4) {
            IJ.error(TITLE, "Open the donor and acceptor intensity images, the nuclear mask, and FLIM input image(s).");
            return;
        }
        String[] titles = new String[ids.length];
        for (int i = 0; i < ids.length; i++) titles[i] = WindowManager.getImage(ids[i]).getTitle();

        // First dialog allows changing the number and meaning of image selectors.
        GenericDialog modeDialog = new GenericDialog(TITLE + " - Step 1/2");
        modeDialog.addChoice("Analysis mode", MODES, MODES[1]);
        modeDialog.addChoice("FLIM input format", FORMATS, FORMATS[0]);
        modeDialog.showDialog();
        if (modeDialog.wasCanceled()) return;
        int mode = modeDialog.getNextChoiceIndex();
        int format = modeDialog.getNextChoiceIndex();

        GenericDialog gd = new GenericDialog(TITLE + " - Step 2/2");
        gd.addChoice("Donor intensity (CH1_DC)", titles, titles[0]);
        gd.addChoice("Acceptor intensity (CH2_DC)", titles, titles[Math.min(1, titles.length - 1)]);
        gd.addChoice("Nuclear mask (CH1_mask)", titles, titles[Math.min(2, titles.length - 1)]);
        if (format == 0) {
            gd.addChoice("Donor phase angle (degrees)", titles, titles[0]);
            gd.addChoice("Donor modulation", titles, titles[0]);
        } else if (format == 1) {
            gd.addChoice("Donor phasor G", titles, titles[0]);
            gd.addChoice("Donor phasor S", titles, titles[0]);
        } else {
            gd.addChoice("FastFLIM mean lifetime (ns)", titles, titles[0]);
        }
        if (format != 2) gd.addNumericField("Modulation frequency (MHz)", 40.0, 3);
        gd.addNumericField("Intensity background (both channels)", 0.0, 3);
        gd.addNumericField("Donor intensity threshold (after background)", 0.0, 3);
        if (mode == 1) {
            gd.addNumericField("Unquenched donor lifetime (ns)", 2.3, 3);
            gd.addNumericField("Donor-to-acceptor bleed-through", 0.0, 4);
            gd.addNumericField("Acceptor/donor extinction coefficient ratio", 1.0, 4);
            gd.addNumericField("Acceptor/donor quantum yield ratio", 1.0, 4);
            gd.addNumericField("Acceptor/donor detection efficiency ratio", 1.0, 4);
        }
        gd.showDialog();
        if (gd.wasCanceled()) return;
        ImagePlus donor = WindowManager.getImage(ids[gd.getNextChoiceIndex()]);
        ImagePlus acceptor = WindowManager.getImage(ids[gd.getNextChoiceIndex()]);
        ImagePlus mask = WindowManager.getImage(ids[gd.getNextChoiceIndex()]);
        ImagePlus flim1 = WindowManager.getImage(ids[gd.getNextChoiceIndex()]);
        ImagePlus flim2 = format == 2 ? null : WindowManager.getImage(ids[gd.getNextChoiceIndex()]);
        double freq = format == 2 ? Double.NaN : gd.getNextNumber();
        double bg = gd.getNextNumber();
        double threshold = gd.getNextNumber();
        double tau0 = mode == 1 ? gd.getNextNumber() : Double.NaN;
        double bt = mode == 1 ? gd.getNextNumber() : Double.NaN;
        double er = mode == 1 ? gd.getNextNumber() : Double.NaN;
        double fr = mode == 1 ? gd.getNextNumber() : Double.NaN;
        double eta = mode == 1 ? gd.getNextNumber() : Double.NaN;
        if (gd.invalidNumber() || !Double.isFinite(bg) || !Double.isFinite(threshold) ||
            (format != 2 && (!Double.isFinite(freq) || freq <= 0)) ||
            (mode == 1 && (!Double.isFinite(tau0) || tau0 <= 0 ||
                !Double.isFinite(bt) || !Double.isFinite(er) || er <= 0 ||
                !Double.isFinite(fr) || fr <= 0 || !Double.isFinite(eta) || eta <= 0))) {
            IJ.error(TITLE, "Invalid numeric parameter(s). Frequency, tau_D and correction ratios must be positive; all entered parameters must be finite.");
            return;
        }
        ImagePlus[] inputs = flim2 == null ?
            new ImagePlus[]{donor, acceptor, mask, flim1} :
            new ImagePlus[]{donor, acceptor, mask, flim1, flim2};
        int width = donor.getWidth(), height = donor.getHeight(), slices = donor.getStackSize();
        for (ImagePlus imp : inputs) {
            if (imp == null || imp.getType() == ImagePlus.COLOR_RGB ||
                imp.getWidth() != width || imp.getHeight() != height || imp.getStackSize() != slices) {
                IJ.error(TITLE, "All inputs must be non-RGB images with identical XY dimensions and stack lengths.");
                return;
            }
        }

        String[] names = mode == 0 ?
            (format == 2 ? new String[]{"A/D intensity ratio", "Mean lifetime (ns)"} :
                new String[]{"A/D intensity ratio", "Phase lifetime (ns)", "Modulation lifetime (ns)"}) :
            (format == 2 ? new String[]{"Quenching-corrected donor intensity", "Acceptor intensity (background and bleed-through corrected)",
                "Corrected A/D concentration ratio", "Mean lifetime (ns)",
                "FRET efficiency", "FRET factor E/(1-E)", "HS compaction parameter (A0)"} :
                new String[]{"Quenching-corrected donor intensity", "Acceptor intensity (background and bleed-through corrected)",
                "Corrected A/D concentration ratio", "Phase lifetime (ns)",
                "Modulation lifetime (ns)", "FRET efficiency", "FRET factor E/(1-E)",
                "HS compaction parameter (A0)"});
        ImageStack[] outputs = new ImageStack[names.length];
        for (int j = 0; j < outputs.length; j++) outputs[j] = new ImageStack(width, height);
        final double omega = 2.0 * Math.PI * freq;
        for (int z = 1; z <= slices; z++) {
            ImageProcessor d = donor.getStack().getProcessor(z);
            ImageProcessor a = acceptor.getStack().getProcessor(z);
            ImageProcessor m = mask.getStack().getProcessor(z);
            ImageProcessor f1 = flim1.getStack().getProcessor(z);
            ImageProcessor f2 = flim2 == null ? null : flim2.getStack().getProcessor(z);
            FloatProcessor[] out = new FloatProcessor[names.length];
            for (int j = 0; j < out.length; j++) out[j] = new FloatProcessor(width, height);
            for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
                double di = d.getf(x, y) - bg;
                double ai = a.getf(x, y) - bg;
                boolean valid = m.getf(x, y) > 0 && di > threshold &&
                    Double.isFinite(di) && Double.isFinite(ai);
                double tp = Double.NaN, tm = Double.NaN;
                if (valid) {
                    double v = f1.getf(x, y);
                    if (format == 2) tp = v;
                    else if (format == 0) {
                        double phase = Math.toRadians(v), mod = f2.getf(x, y);
                        tp = 1000.0 * Math.tan(phase) / omega;
                        if (mod > 0 && mod <= 1) tm = 1000.0 * Math.sqrt(1.0 / (mod * mod) - 1.0) / omega;
                    } else {
                        double g = v, s = f2.getf(x, y), mod2 = g * g + s * s;
                        // Phase is reconstructed using atan2; the physical positive-lifetime branch is required.
                        tp = 1000.0 * Math.tan(Math.atan2(s, g)) / omega;
                        if (mod2 > 0 && mod2 <= 1) tm = 1000.0 * Math.sqrt(1.0 / mod2 - 1.0) / omega;
                    }
                }
                double[] values;
                if (mode == 0) {
                    values = format == 2 ? new double[]{ai / di, tp} : new double[]{ai / di, tp, tm};
                } else {
                    double efficiency = 1.0 - tp / tau0;
                    double correctedDonor = di * tau0 / tp;
                    double correctedAcceptor = ai - bt * di;
                    double concentrationRatio = (correctedAcceptor - correctedDonor * efficiency * fr * eta) /
                        (correctedDonor * er * fr * eta);
                    double fretFactor = efficiency / (1.0 - efficiency);
                    double a0 = fretFactor / concentrationRatio;
                    if (a0 < 0 || a0 > 35) a0 = Double.NaN;
                    values = format == 2 ? new double[]{correctedDonor, correctedAcceptor,
                        concentrationRatio, tp, efficiency, fretFactor, a0} :
                        new double[]{correctedDonor, correctedAcceptor,
                            concentrationRatio, tp, tm, efficiency, fretFactor, a0};
                }
                for (int j = 0; j < out.length; j++) {
                    double value = valid ? values[j] : Double.NaN;
                    out[j].setf(x, y, (float) value);
                }
            }
            for (int j = 0; j < out.length; j++) outputs[j].addSlice(donor.getStack().getSliceLabel(z), out[j]);
            IJ.showProgress(z, slices);
        }
        for (int j = 0; j < names.length; j++) {
            ImagePlus result = new ImagePlus("HS-FLIM - " + names[j], outputs[j]);
            result.setCalibration(donor.getCalibration().copy());
            result.show();
        }
        IJ.showStatus("HS-FLIM analysis complete (" + slices + " slice(s))");
    }
}
