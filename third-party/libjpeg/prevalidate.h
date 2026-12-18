/* PROVENANCE: our own code (emcc bridge/shim for the vendored library). Category: GLUE.
 *
 * EXHAUSTIVE structural pre-validation of a JPEG stream, derived SPEC-FIRST
 * from the vendored IJG tree (OpenJDK libjavajpeg, jpeg-6b + Sun patches):
 * every decode-path ERREXIT site was enumerated (grep ERREXIT over the 25
 * decode TUs) and each condition is either replicated here or proven
 * unreachable from the shim's fixed call sequence. Inside entropy-coded
 * data IJG only warns and recovers by design (fake-EOI source manager,
 * JWRN_*), so structural validation is sufficient. Under wasmi there is no
 * longjmp/EH: error_exit cannot unwind, so the ONLY way to a trap-free
 * decoder is to make error_exit unreachable.
 *
 * This header is shared VERBATIM by the wasm shim (shim-emcc.c) and the
 * native vector suite (vectors-main.c) which tests the spec DIRECTLY: one
 * crafted input per rejected condition must fire error_exit natively AND be
 * rejected here; weird-but-decodable inputs must decode natively AND be
 * accepted here; a mutation belt runs on top as a secondary net.
 *
 * Audit map (decode-path ERREXIT code -> disposition):
 *   NO_SOI / SOI_DUPLICATE / SOF_DUPLICATE / SOS_NO_SOF / SOF_NO_SOS /
 *   NO_IMAGE / BAD_LENGTH ............... marker walk + ordering + framing
 *   UNKNOWN_MARKER (jdmarker.c:746 save_markers path) unreachable; reserved
 *      markers only WARN in this tree (Sun 4511441) but are REJECTED here:
 *      IJG resyncs INSIDE their payload, unsafe to mirror in a linear walk
 *   SOF_UNSUPPORTED (SOF3/5/6/7/11/13/14/15, JPG) and ARITH_NOTIMPL
 *      (SOF9/10 pass the marker stage, die in jdmaster) ... only SOF0/1/2
 *   EMPTY_IMAGE / IMAGE_TOO_BIG ......... dims > 0, <= 65500 each
 *      (JPEG_MAX_DIMENSION), w*h capped so the RGBA payload fits the output
 *      buffer (pre-existing ABI cap), which also bounds the memory arena
 *   BAD_PRECISION ....................... precision == 8 (BITS_IN_JSAMPLE)
 *   COMPONENT_COUNT / CONVERSION_NOTIMPL / BAD_J_COLORSPACE ... 1 or 3
 *      components (2/4-comp -> JCS_UNKNOWN/CMYK -> CONVERSION_NOTIMPL on
 *      the shim's JCS_RGB request); SOS selectors resolve into SOF, unique
 *   BAD_COMPONENT_ID .................... SOS selector matching (dup SOF
 *      component ids also rejected: strictly tighter than IJG first-match)
 *   BAD_SAMPLING / FRACT_SAMPLE_NOTIMPL . factors 1..4, max ratios integral
 *   BAD_MCU_SIZE ........................ interleaved scan: sum of h*v over
 *      scan components <= 10 (D_MAX_BLOCKS_IN_MCU, jdinput per_scan_setup)
 *   DQT_INDEX / DHT_INDEX / NO_QUANT_TABLE / NO_HUFF_TABLE / BAD_HUFF_TABLE
 *      DQT/DHT parsed (ids <= 3, precision, exact framing, Kraft/code-space
 *      check identical to jpeg_make_d_derived_tbl, DC symbols <= 15), and
 *      PER-SCAN table presence: sequential derives BOTH tables per scanned
 *      component; progressive needs DC table on first DC band, AC table on
 *      AC bands (refinement DC needs none); quant table per scanned comp
 *   BAD_PROGRESSION ..................... exact start_pass_phuff_decoder
 *      conditions (DC band Se==0; AC band Ss<=Se<=63 single-comp;
 *      Ah!=0 -> Al==Ah-1; Al<=13). Sequential Ss/Se/Ah/Al NOT validated:
 *      start_pass_huff_decoder only warns (JWRN_NOT_SEQUENTIAL)
 *   EOI_EXPECTED ........................ 2nd SOS only if 1st scan was
 *      partial (ns < ncomp) or progressive (has_multiple_scans, jdinput.c)
 *   DAC_INDEX / DAC_VALUE ............... unreachable: D_ARITH not
 *      compiled, get_dac == skip_variable (DAC accepted, length-skipped)
 *   OUT_OF_MEMORY / NO_BACKING_STORE .... bounded: <= 2M px caps coef
 *      arrays ~12.6 MB + row buffers; 64 MB module, 16 MB static ABI bufs
 *   WIDTH_OVERFLOW / TOO_LITTLE_DATA / QUANT_* / CCIR601_NOTIMPL /
 *   BAD_STATE / BAD_BUFFER_MODE / MODE_CHANGE / NOT_COMPILED / NOTIMPL /
 *   BAD_DCTSIZE / VIRTUAL_BUG / BAD_VIRTUAL_ACCESS / BAD_POOL_ID /
 *   BAD_ALLOC_CHUNK / BAD_ALIGN_TYPE / BAD_STRUCT_SIZE / BAD_LIB_VERSION /
 *   BUFFER_SIZE ......................... unreachable: fixed call sequence,
 *      no quantization, no raw-data/buffered-image mode, dims bounded,
 *      same-compiler struct sizes, CCIR601_sampling never set
 *
 * The walk continues THROUGH entropy data (skipping stuffed 0xFF00 and
 * RSTn) so multi-scan streams have every scan validated. Truncation inside
 * entropy data is ACCEPTED (fake-EOI recovery, warnings only); truncation
 * inside a marker segment is rejected (fake EOI bytes would be parsed as
 * segment payload). Bytes between markers are rejected (IJG skips them
 * with a warning: strictly tighter, never trap-prone).
 */
#ifndef PLANTUMLWASM_JPEG_PREVALIDATE_H
#define PLANTUMLWASM_JPEG_PREVALIDATE_H

#include <stdint.h>

#define PV_MAX_PIXELS (2 * 1024 * 1024 - 16)   /* RGBA payload < 8 MB output buffer */

static int pv_u16(const uint8_t *p) { return (p[0] << 8) | p[1]; }

static int pv_huff_ok(const uint8_t *bits /* [1..16] at bits-1 */) {
    /* jpeg_make_d_derived_tbl: generate codes of each length; the running
     * code may never exceed the length's code space. */
    long code = 0;
    int total = 0;
    for (int l = 1; l <= 16; l++) {
        int n = bits[l - 1];
        if (n < 0 || n > 256) return 0;
        total += n;
        code += n;
        if (code > (1L << l)) return 0;
        code <<= 1;
    }
    return total >= 1 && total <= 256;
}

static int jpeg_prevalidate(const uint8_t *p, int len) {
    if (len < 4 || p[0] != 0xFF || p[1] != 0xD8) return 0;      /* SOI */
    int i = 2;

    int sof_seen = 0, progressive = 0, eoi = 0, scan_seen = 0;
    int ncomp = 0;
    int comp_id[4], comp_h[4], comp_v[4], comp_tq[4];
    int hmax = 0, vmax = 0;
    int dqt_defined = 0;             /* bitmask Tq 0..3 */
    int dht_dc = 0, dht_ac = 0;      /* bitmask Th 0..3 */
    int in_scan_data = 0;
    int multi_ok = 0;

    while (i < len) {
        if (in_scan_data) {
            /* Skip entropy-coded bytes: stop at 0xFF followed by a real
             * marker (not 0x00 stuffing, not RST0..7). */
            if (p[i] != 0xFF) { i++; continue; }
            if (i + 1 >= len) return 0;                          /* truncated */
            uint8_t m = p[i + 1];
            if (m == 0x00 || (m >= 0xD0 && m <= 0xD7)) { i += 2; continue; }
            in_scan_data = 0;
            continue;
        }
        if (i + 2 > len) return 0;
        if (p[i] != 0xFF) return 0;
        uint8_t m = p[i + 1];

        if (m == 0xD8) return 0;                                 /* SOI_DUPLICATE */
        if (m == 0xD9) { eoi = 1; break; }                       /* EOI */
        if (m == 0x01 || (m >= 0xD0 && m <= 0xD7)) { i += 2; continue; }
        if (m == 0xFF) { i++; continue; }                        /* fill byte */

        if (i + 4 > len) return 0;
        int seglen = pv_u16(p + i + 2);
        if (seglen < 2 || i + 2 + seglen > len) return 0;        /* BAD_LENGTH */
        const uint8_t *seg = p + i + 4;                          /* payload */
        int paylen = seglen - 2;

        if (m == 0xC0 || m == 0xC1 || m == 0xC2) {               /* SOF0/1/2 */
            if (sof_seen) return 0;                              /* SOF_DUPLICATE */
            if (paylen < 6) return 0;
            int prec = seg[0];
            long h = pv_u16(seg + 1), w = pv_u16(seg + 3);
            int nc = seg[5];
            if (prec != 8) return 0;
            if (w <= 0 || h <= 0 || w * h > PV_MAX_PIXELS) return 0;
            if (w > 65500 || h > 65500) return 0;            /* JPEG_MAX_DIMENSION */
            if (nc != 1 && nc != 3) return 0;                    /* RGB target */
            if (paylen != 6 + 3 * nc) return 0;
            for (int c = 0; c < nc; c++) {
                comp_id[c] = seg[6 + 3 * c];
                int hv = seg[7 + 3 * c];
                comp_h[c] = hv >> 4; comp_v[c] = hv & 15;
                comp_tq[c] = seg[8 + 3 * c];
                if (comp_h[c] < 1 || comp_h[c] > 4) return 0;
                if (comp_v[c] < 1 || comp_v[c] > 4) return 0;
                if (comp_tq[c] > 3) return 0;
                for (int k = 0; k < c; k++)
                    if (comp_id[k] == comp_id[c]) return 0;      /* dup id */
                if (comp_h[c] > hmax) hmax = comp_h[c];
                if (comp_v[c] > vmax) vmax = comp_v[c];
            }
            for (int c = 0; c < nc; c++)                          /* FRACT_SAMPLE */
                if (hmax % comp_h[c] != 0 || vmax % comp_v[c] != 0) return 0;
            ncomp = nc;
            sof_seen = 1;
            progressive = (m == 0xC2);
        } else if (m >= 0xC3 && m <= 0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) {
            return 0;                                            /* SOF_UNSUPPORTED */
        } else if (m == 0xC4) {                                  /* DHT */
            int q = 0;
            while (q < paylen) {
                if (q + 17 > paylen) return 0;
                int tc = seg[q] >> 4, th = seg[q] & 15;
                if (tc > 1 || th > 3) return 0;
                if (!pv_huff_ok(seg + q + 1)) return 0;          /* BAD_HUFF_TABLE */
                int nsym = 0;
                for (int l = 0; l < 16; l++) nsym += seg[q + 1 + l];
                if (q + 17 + nsym > paylen) return 0;
                if (tc == 0)
                    for (int y = 0; y < nsym; y++)
                        if (seg[q + 17 + y] > 15) return 0;  /* DC symbol range */
                if (tc == 0) dht_dc |= 1 << th; else dht_ac |= 1 << th;
                q += 17 + nsym;
            }
            if (q != paylen) return 0;
        } else if (m == 0xDB) {                                  /* DQT */
            int q = 0;
            while (q < paylen) {
                int pq = seg[q] >> 4, tq = seg[q] & 15;
                if (pq > 1 || tq > 3) return 0;
                int tbl = 1 + 64 * (pq + 1);
                if (q + tbl > paylen) return 0;
                dqt_defined |= 1 << tq;
                q += tbl;
            }
            if (q != paylen) return 0;
        } else if (m == 0xDA) {                                  /* SOS */
            if (!sof_seen) return 0;                             /* SOS_NO_SOF */
            if (scan_seen && !multi_ok) return 0;                /* EOI_EXPECTED */
            if (paylen < 1) return 0;
            int ns = seg[0];
            if (ns < 1 || ns > 4) return 0;
            if (paylen != 1 + 2 * ns + 3) return 0;              /* BAD_LENGTH */
            int scan_dc[4], scan_ac[4], scan_ci[4];
            for (int s = 0; s < ns; s++) {
                int cs = seg[1 + 2 * s];
                int ci = -1;
                for (int c = 0; c < ncomp; c++) if (comp_id[c] == cs) ci = c;
                if (ci < 0) return 0;                            /* BAD_COMPONENT_ID */
                for (int k = 0; k < s; k++)
                    if (scan_ci[k] == ci) return 0;              /* dup in scan */
                scan_ci[s] = ci;
                scan_dc[s] = seg[2 + 2 * s] >> 4;
                scan_ac[s] = seg[2 + 2 * s] & 15;
                if (scan_dc[s] > 3 || scan_ac[s] > 3) return 0;
                /* quant table must exist for every scanned component */
                if (!(dqt_defined & (1 << comp_tq[ci]))) return 0;
            }
            if (ns > 1) {                                    /* BAD_MCU_SIZE */
                int blk = 0;
                for (int s = 0; s < ns; s++)
                    blk += comp_h[scan_ci[s]] * comp_v[scan_ci[s]];
                if (blk > 10) return 0;      /* D_MAX_BLOCKS_IN_MCU */
            }
            int ss = seg[1 + 2 * ns], se = seg[2 + 2 * ns];
            int ah = seg[3 + 2 * ns] >> 4, al = seg[3 + 2 * ns] & 15;
            if (progressive) {
                /* start_pass_phuff_decoder, exact conditions */
                if (ss == 0) { if (se != 0) return 0; }          /* DC band shape */
                else { if (ss > se || se > 63) return 0;
                       if (ns != 1) return 0; }                  /* AC single comp */
                if (ah != 0 && al != ah - 1) return 0;           /* successive approx */
                if (al > 13) return 0;
                for (int s = 0; s < ns; s++) {
                    if (ss == 0 && ah == 0 && !(dht_dc & (1 << scan_dc[s]))) return 0;
                    if (ss > 0 && !(dht_ac & (1 << scan_ac[s]))) return 0;
                }
            } else {
                /* Ss/Se/Ah/Al NOT validated here: start_pass_huff_decoder only
                 * warns (JWRN_NOT_SEQUENTIAL) and decodes ignoring them.
                 * It derives BOTH tables for every scanned component. */
                for (int s = 0; s < ns; s++) {
                    if (!(dht_dc & (1 << scan_dc[s]))) return 0;
                    if (!(dht_ac & (1 << scan_ac[s]))) return 0;
                }
            }
            if (!scan_seen)
                multi_ok = progressive || ns < ncomp;            /* jdinput.c:118 */
            in_scan_data = 1;
            scan_seen = 1;
            i += 2 + seglen;
            continue;
        } else if (m == 0xDC || m == 0xDD || m == 0xCC
                || (m >= 0xE0 && m <= 0xEF) || m == 0xFE) {
            /* DNL/DRI/DAC/APPn/COM: length-framed, content-free here (DAC is
             * skip_variable when arith is not compiled, and arith SOFs are
             * rejected anyway). DRI payload is fixed-size.
             * DHP/EXP/RESn stay rejected: the Sun tree only WARNS on them
             * (bug 4511441) then resyncs INSIDE their payload, an
             * interpretation this linear walk cannot reproduce safely. */
            if (m == 0xDD && seglen != 4) return 0;
        } else {
            return 0;                                            /* UNKNOWN_MARKER */
        }
        i += 2 + seglen;
    }

    /* SOF_NO_SOS / NO_IMAGE: at least one fully validated scan. A stream
     * ending inside entropy data is fine (the source manager fakes an EOI;
     * IJG recovers with warnings). */
    (void)eoi;
    return sof_seen && scan_seen;
}

#endif
