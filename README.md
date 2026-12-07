# HS-FLIM Analysis — v1.0 RC3

ImageJ/Fiji Java plugin for donor-only frequency-domain FLIM analysis and Hoechst–SYTO (HS) compaction analysis.

## Installation

Save `HS_FLIM_Analysis.java` in the Fiji `plugins` directory, then compile it using Fiji's Java plugin compiler (or open the source in the Script Editor, select Java, and run). The class name and filename must match. A working Fiji installation with ImageJ 1.x is required.

## Modes

Select **Donor only** or **Donor / Acceptor (HS method)**, followed by one of three input formats: **Phase / Modulation**, **Phasor G / S**, or **FastFLIM mean lifetime**.

All modes require donor intensity (`CH1_DC`), acceptor intensity (`CH2_DC`), and a nuclear mask (`CH1_mask`). The donor-only mode still requires acceptor intensity because it outputs an A/D intensity ratio. Phase/Modulation and G/S modes each require two additional FLIM images; FastFLIM requires a single mean lifetime image (ns). All inputs must have identical XY dimensions and stack lengths. Each slice is processed independently.

The image names in parentheses (`CH1_DC`, `CH2_DC`, and `CH1_mask`) are examples based on the original acquisition workflow; users can select images with any filename.

## Parameters

The plugin supports two types of FLIM data input:

- **Frequency-domain (phasor) FLIM:** requires two images containing either the phase angle and modulation (Phase / Modulation mode) or the phasor coordinates G and S (Phasor G / S mode). Both modes require the modulation frequency (MHz) to calculate the fluorescence lifetimes.
- **FastFLIM:** requires a single image containing the average fluorescence lifetime, expressed in nanoseconds (ns). No modulation frequency is required.

All analysis modes require a common intensity background, which is subtracted from both donor and acceptor intensity images, and a donor intensity threshold applied after background subtraction.

The **Donor / Acceptor (HS method)** analysis additionally requires the following parameters: unquenched donor lifetime (ns), donor-to-acceptor bleed-through coefficient, acceptor/donor extinction coefficient ratio, acceptor/donor quantum yield ratio, and acceptor/donor detection efficiency ratio.

## Core calculations

For modulation frequency f in MHz, angular frequency is 2πf. Phase lifetime is `1000*tan(phi)/(2πf)` (phi in radians); modulation lifetime is `1000*sqrt(1/m² - 1)/(2πf)`. In G/S mode, `phi=atan2(S,G)` and `m²=G²+S²`. FastFLIM uses the supplied mean lifetime in ns directly in place of phase lifetime. These lifetime estimators need not agree for multiexponential decays.

HS mode uses the fully corrected formula: `E=1-tau/tau_D`; `D_corr=D*tau_D/tau`; `A_corr=A-BT*D`; `R=(A_corr-D_corr*E*fr*eta)/(D_corr*er*fr*eta)`; `A0=[E/(1-E)]/R`. D and A are background-subtracted intensities. A0 values outside [0,35] are set to NaN.

## Outputs

Donor-only: A/D intensity ratio and phase/modulation lifetimes, or mean lifetime for FastFLIM. HS: quenching-corrected donor intensity; background/bleed-through-corrected acceptor intensity; corrected A/D concentration ratio; lifetime map(s); FRET efficiency; E/(1-E); HS compaction parameter A0. Output pixels outside the nuclear mask or below the donor intensity threshold are NaN.
