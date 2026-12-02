/* PROVENANCE: our own test harness. Category: GLUE (test, native-only,
 * never shipped in the wasm).
 *
 * Spec-driven proof that jpeg_decode is trap-free: this compiles the REAL
 * shim (shim-emcc.c, PV_NATIVE_TEST reroutes error_exit to a longjmp) with
 * the vendored IJG tree, natively, and runs:
 *
 *  1. DIRECTED VECTORS, one per rejected condition of the spec audit in
 *     prevalidate.h: each crafted input must fire error_exit natively
 *     (proving the ERREXIT condition is real and reachable) AND be rejected
 *     by jpeg_prevalidate (proving coverage). Weird-but-decodable inputs
 *     must decode natively AND be accepted (bounding over-strictness).
 *  2. SEED CHECKS: real encoder output (ImageIO files in argv[1]) must be
 *     accepted and decode.
 *  3. A MUTATION BELT (argv[2] iterations) as a secondary net on top of the
 *     directed suite: invariant pv(x)==1 => decode(x) never longjmps.
 *
 * Run: vectors-native.sh (builds seeds, compiles, executes).
 */
#define PV_NATIVE_TEST
#include <setjmp.h>

#include "shim-emcc.c"

static jmp_buf pv_jmp;
static int pv_last_err = -1;

void pv_test_error_exit(j_common_ptr cinfo) {
    pv_last_err = cinfo->err->msg_code;
    longjmp(pv_jmp, 1);
}

#define DECODE_ERREXIT (-100)

static int decode_bytes(const uint8_t *buf, int len, int skip_pv) {
    if (len <= 0 || len > (int)sizeof(input_buf)) return -1;
    memcpy(input_buf, buf, (size_t)len);
    pv_skip_prevalidate = skip_pv;
    pv_last_err = -1;
    if (setjmp(pv_jmp)) { pv_skip_prevalidate = 0; return DECODE_ERREXIT; }
    int r = jpeg_decode(len);
    pv_skip_prevalidate = 0;
    return r;
}

static const char *err_name(int code) {
    static struct jpeg_error_mgr tmp;
    if (code < 0) return "(none)";
    jpeg_std_error(&tmp);
    if (code > tmp.last_jpeg_message) return "(out of range)";
    return tmp.jpeg_message_table[code];
}

/* ---- stream builder ----------------------------------------------------- */
typedef struct { uint8_t b[600000]; int n; } jb;

static void put(jb *j, int v)   { j->b[j->n++] = (uint8_t)v; }
static void put16(jb *j, int v) { put(j, v >> 8); put(j, v & 0xff); }
static void mk(jb *j, int m)    { put(j, 0xFF); put(j, m); }
static void raw(jb *j, const uint8_t *p, int n) { memcpy(j->b + j->n, p, (size_t)n); j->n += n; }

static void e_soi(jb *j) { mk(j, 0xD8); }
static void e_eoi(jb *j) { mk(j, 0xD9); }

static void e_dqt(jb *j, int tq) {
    mk(j, 0xDB); put16(j, 2 + 65);
    put(j, tq);
    for (int i = 0; i < 64; i++) put(j, 16);
}
static void e_dqt16(jb *j, int tq) {
    mk(j, 0xDB); put16(j, 2 + 129);
    put(j, 0x10 | tq);
    for (int i = 0; i < 64; i++) put16(j, 16);
}
static void e_sof(jb *j, int marker, int prec, int w, int h, int nc,
                  const int *id, const int *hs, const int *vs, const int *tq) {
    mk(j, marker); put16(j, 2 + 6 + 3 * nc);
    put(j, prec); put16(j, h); put16(j, w); put(j, nc);
    for (int c = 0; c < nc; c++) {
        put(j, id[c]); put(j, (hs[c] << 4) | vs[c]); put(j, tq[c]);
    }
}
/* Minimal valid table: one 1-bit code for symbol `sym0`. */
static void e_dht(jb *j, int tc, int th, int sym0) {
    mk(j, 0xC4); put16(j, 2 + 17 + 1);
    put(j, (tc << 4) | th);
    put(j, 1); for (int i = 1; i < 16; i++) put(j, 0);
    put(j, sym0);
}
static void e_dht_bad_kraft(jb *j, int tc, int th) {
    mk(j, 0xC4); put16(j, 2 + 17 + 3);
    put(j, (tc << 4) | th);
    put(j, 3); for (int i = 1; i < 16; i++) put(j, 0);   /* 3 codes of length 1 */
    put(j, 0); put(j, 1); put(j, 2);
}
static void e_sos(jb *j, int ns, const int *sel, const int *dc, const int *ac,
                  int ss, int se, int ahal) {
    mk(j, 0xDA); put16(j, 2 + 1 + 2 * ns + 3);
    put(j, ns);
    for (int s = 0; s < ns; s++) { put(j, sel[s]); put(j, (dc[s] << 4) | ac[s]); }
    put(j, ss); put(j, se); put(j, ahal);
}
static void e_entropy(jb *j, int n) { for (int i = 0; i < n; i++) put(j, 0x00); }

static const int ID1[] = {1}, S1[] = {1}, TQ0[] = {0};
static const int ID3[] = {1, 2, 3}, TQ000[] = {0, 0, 0};
static const int SAMP211[] = {2, 1, 1}, SAMP111[] = {1, 1, 1};
static const int T0[] = {0, 0, 0};

/* base: 16x16 grayscale-ish 1-component baseline, entropy all-zero bits
 * (our 1-code tables decode them as zero diffs / immediate EOB). */
static void base_gray(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void base_color(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 3, ID3, SAMP211, SAMP211, TQ000);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 3, ID3, T0, T0, 0, 63, 0); e_entropy(j, 128); e_eoi(j);
}

/* ---- directed vectors --------------------------------------------------- */
static void v_no_soi(jb *j)   { base_gray(j); j->b[0] = 0x89; j->b[1] = 0x50; }
static void v_dup_soi(jb *j)  { e_soi(j); base_gray(j); }

static void v_sof_marker(jb *j, int marker) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, marker, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_sof3_lossless(jb *j)  { v_sof_marker(j, 0xC3); }
static void v_sof9_arith(jb *j)     { v_sof_marker(j, 0xC9); }
static void v_precision12(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 12, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_two_comps(jb *j) {
    static const int id[] = {1, 2}, s[] = {1, 1}, tq[] = {0, 0};
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 2, id, s, s, tq);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 2, id, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_four_comps(jb *j) {
    static const int id[] = {1, 2, 3, 4}, s[] = {1, 1, 1, 1}, tq[] = {0, 0, 0, 0};
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 4, id, s, s, tq);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 4, id, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_zero_height(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 0, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_too_wide(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 65535, 30, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_dht_kraft(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht_bad_kraft(j, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_dht_dc_sym200(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 200); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_sos_before_sof(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_sos_bad_selector(jb *j) {
    static const int sel[] = {99};
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, sel, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_sos_dup_comp(jb *j) {
    static const int sel[] = {1, 1, 2};
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 3, ID3, SAMP111, SAMP111, TQ000);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 3, sel, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_missing_dht(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_missing_dqt(jb *j) {
    e_soi(j);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_mcu_too_big(jb *j) {
    static const int s[] = {2, 2, 2};                    /* 4+4+4 = 12 > 10 */
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 3, ID3, s, s, TQ000);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 3, ID3, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_fract_sampling(jb *j) {
    static const int hs[] = {3, 2, 1}, vs[] = {1, 1, 1}; /* 3 % 2 != 0 */
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 3, ID3, hs, vs, TQ000);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 3, ID3, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_dup_sof(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_sof_no_sos(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_eoi(j);
}
static void v_bad_seg_length(jb *j) {
    e_soi(j);
    mk(j, 0xDB); put16(j, 40);                           /* frames 38 of 65 */
    put(j, 0); for (int i = 0; i < 64; i++) put(j, 16);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_dri_bad_length(jb *j) {
    e_soi(j); e_dqt(j, 0);
    mk(j, 0xDD); put16(j, 5); put(j, 0); put(j, 2); put(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_marker_jpg(jb *j) {
    e_soi(j); e_dqt(j, 0);
    mk(j, 0xC8); put16(j, 4); put(j, 0); put(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_second_sos_sequential(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64);
    e_eoi(j);
}
static void v_truncated_in_dqt(jb *j) {
    e_soi(j);
    mk(j, 0xDB); put16(j, 2 + 65);
    put(j, 0); for (int i = 0; i < 20; i++) put(j, 16);  /* cut mid-table */
}
static void v_prog_ac_multicomp(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC2, 8, 16, 16, 3, ID3, SAMP111, SAMP111, TQ000);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 3, ID3, T0, T0, 1, 5, 0); e_entropy(j, 64); e_eoi(j);
}
static void v_prog_bad_refine(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC2, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 0, 0x20);                /* Ah=2, Al=0 */
    e_entropy(j, 64); e_eoi(j);
}
static void v_prog_se_dc(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC2, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 5, 0);                   /* DC band Se != 0 */
    e_entropy(j, 64); e_eoi(j);
}
static void v_prog_missing_ac(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC2, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0);                                   /* DC table only */
    e_sos(j, 1, ID1, T0, T0, 0, 0, 0x01);                /* DC first, Al=1 */
    e_entropy(j, 16);
    e_sos(j, 1, ID1, T0, T0, 1, 63, 0x10);               /* AC, table absent */
    e_entropy(j, 16); e_eoi(j);
}
/* ABI cap: valid stream, 2000x1500 = 3M px > 2M cap. pv rejects, IJG is
 * fine with it: the shim then answers -2 territory only via prevalidation
 * (documented divergence, tested as native-decode-ok + pv-reject). */
static void v_pixels_over_cap(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 2000, 1500, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 2048); e_eoi(j);
}

/* ---- weird but decodable: pv must ACCEPT, native must decode ------------ */
static void p_seq_garbage_ssse(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 9, 20, 0x13);               /* JWRN only */
    e_entropy(j, 64); e_eoi(j);
}
static void p_dac_segment(jb *j) {
    e_soi(j); e_dqt(j, 0);
    mk(j, 0xCC); put16(j, 4); put(j, 0); put(j, 5);      /* skipped */
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void p_seq_two_scans(jb *j) {
    static const int sel2[] = {2, 3};
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 3, ID3, SAMP111, SAMP111, TQ000);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 32);
    e_sos(j, 2, sel2, T0, T0, 0, 63, 0); e_entropy(j, 32);
    e_eoi(j);
}
static void p_prog_dc_only(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC2, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 0, 0x01); e_entropy(j, 16); e_eoi(j);
}
static void p_prog_dc_refine(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC2, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 0, 0x01); e_entropy(j, 16);
    e_sos(j, 1, ID1, T0, T0, 0, 0, 0x10); e_entropy(j, 16);  /* no table needed */
    e_eoi(j);
}
static void p_restart_markers(jb *j) {
    e_soi(j); e_dqt(j, 0);
    mk(j, 0xDD); put16(j, 4); put16(j, 1);               /* DRI interval 1 */
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0);
    e_entropy(j, 8); mk(j, 0xD0); e_entropy(j, 8); mk(j, 0xD1); e_entropy(j, 8);
    e_eoi(j);
}
static void p_trailing_garbage(jb *j) {
    base_gray(j);
    static const uint8_t g[] = "trailing garbage after EOI";
    raw(j, g, (int)sizeof(g));
}
static void p_fill_ff(jb *j) {
    e_soi(j); put(j, 0xFF); put(j, 0xFF);                /* fill bytes */
    e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void p_dqt16(jb *j) {
    e_soi(j); e_dqt16(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void p_com_appn(jb *j) {
    static const uint8_t c[] = "a comment";
    e_soi(j);
    mk(j, 0xFE); put16(j, 2 + (int)sizeof(c)); raw(j, c, (int)sizeof(c));
    mk(j, 0xE7); put16(j, 2 + 4); put(j, 1); put(j, 2); put(j, 3); put(j, 4);
    e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 64); e_eoi(j);
}
static void p_truncated_entropy(jb *j) {
    e_soi(j); e_dqt(j, 0);
    e_sof(j, 0xC0, 8, 16, 16, 1, ID1, S1, S1, TQ0);
    e_dht(j, 0, 0, 0); e_dht(j, 1, 0, 0);
    e_sos(j, 1, ID1, T0, T0, 0, 63, 0); e_entropy(j, 3); /* no EOI: fake-EOI recovery */
}
static void p_base_color(jb *j) { base_color(j); }

typedef struct {
    const char *name;
    int expect_pv;                 /* jpeg_prevalidate verdict */
    int expect_native_err;         /* 1 = error_exit must fire (pv off) */
    void (*build)(jb *);
} vec;

static const vec VECTORS[] = {
    { "no_soi",                 0, 1, v_no_soi },
    { "dup_soi",                0, 1, v_dup_soi },
    { "sof3_lossless",          0, 1, v_sof3_lossless },
    { "sof9_arith",             0, 1, v_sof9_arith },
    { "precision_12",           0, 1, v_precision12 },
    { "two_components",         0, 1, v_two_comps },
    { "four_components_cmyk",   0, 1, v_four_comps },
    { "zero_height",            0, 1, v_zero_height },
    { "dim_over_65500",         0, 1, v_too_wide },
    { "dht_kraft_violation",    0, 1, v_dht_kraft },
    { "dht_dc_symbol_200",      0, 1, v_dht_dc_sym200 },
    { "sos_before_sof",         0, 1, v_sos_before_sof },
    { "sos_bad_selector",       0, 1, v_sos_bad_selector },
    { "sos_dup_component",      0, 1, v_sos_dup_comp },
    { "missing_dht",            0, 1, v_missing_dht },
    { "missing_dqt",            0, 1, v_missing_dqt },
    { "mcu_over_10_blocks",     0, 1, v_mcu_too_big },
    { "fractional_sampling",    0, 1, v_fract_sampling },
    { "dup_sof",                0, 1, v_dup_sof },
    { "sof_no_sos",             0, 1, v_sof_no_sos },
    { "bad_segment_length",     0, 1, v_bad_seg_length },
    { "dri_bad_length",         0, 1, v_dri_bad_length },
    { "marker_jpg_c8",          0, 1, v_marker_jpg },
    { "second_sos_sequential",  0, 1, v_second_sos_sequential },
    { "truncated_in_dqt",       0, 1, v_truncated_in_dqt },
    { "prog_ac_multicomp",      0, 1, v_prog_ac_multicomp },
    { "prog_bad_refine",        0, 1, v_prog_bad_refine },
    { "prog_se_on_dc_band",     0, 1, v_prog_se_dc },
    { "prog_missing_ac_table",  0, 1, v_prog_missing_ac },
    { "pixels_over_abi_cap",    0, 0, v_pixels_over_cap },
    { "seq_garbage_ss_se",      1, 0, p_seq_garbage_ssse },
    { "dac_segment_skipped",    1, 0, p_dac_segment },
    { "seq_two_scans_partial",  1, 0, p_seq_two_scans },
    { "prog_dc_only",           1, 0, p_prog_dc_only },
    { "prog_dc_refine_no_tbl",  1, 0, p_prog_dc_refine },
    { "restart_markers",        1, 0, p_restart_markers },
    { "trailing_garbage",       1, 0, p_trailing_garbage },
    { "ff_fill_bytes",          1, 0, p_fill_ff },
    { "dqt_16bit",              1, 0, p_dqt16 },
    { "com_and_appn",           1, 0, p_com_appn },
    { "truncated_entropy",      1, 0, p_truncated_entropy },
    { "base_color_420",         1, 0, p_base_color },
};

/* ---- deterministic PRNG (fixed seed: reproducible runs) ----------------- */
static uint64_t rng_state = 0x9E3779B97F4A7C15ull;
static uint64_t rng(void) {
    rng_state ^= rng_state << 13;
    rng_state ^= rng_state >> 7;
    rng_state ^= rng_state << 17;
    return rng_state;
}

static uint8_t *seeds[64];
static int seed_len[64];
static int n_seeds = 0;

static int quick_pixels_ok(const uint8_t *p, int len) {
    /* Only attempt native decode when SOF dims are sane for a host malloc. */
    for (int i = 2; i + 9 < len; i++) {
        if (p[i] == 0xFF && (p[i + 1] == 0xC0 || p[i + 1] == 0xC1 || p[i + 1] == 0xC2)) {
            long h = (p[i + 5] << 8) | p[i + 6];
            long w = (p[i + 7] << 8) | p[i + 8];
            return w * h <= 4L * 1024 * 1024;
        }
    }
    return 1;
}

int main(int argc, char **argv) {
    const char *seed_dir = argc > 1 ? argv[1] : NULL;
    long belt_iters = argc > 2 ? atol(argv[2]) : 20000;
    int failures = 0;

    /* 1. directed vectors */
    printf("=== directed vectors (%d) ===\n", (int)(sizeof(VECTORS) / sizeof(VECTORS[0])));
    static jb j;
    for (size_t v = 0; v < sizeof(VECTORS) / sizeof(VECTORS[0]); v++) {
        const vec *V = &VECTORS[v];
        j.n = 0;
        V->build(&j);
        int pv = jpeg_prevalidate(j.b, j.n);
        int nat = decode_bytes(j.b, j.n, 1);            /* pv OFF: raw decoder */
        int nat_err = (nat == DECODE_ERREXIT);
        int ok = (pv == V->expect_pv) && (nat_err == V->expect_native_err);
        printf("%-24s pv=%d (want %d)  native=%s%s%s  %s\n",
               V->name, pv, V->expect_pv,
               nat_err ? "ERREXIT[" : "ok(",
               nat_err ? err_name(pv_last_err) : "",
               nat_err ? "]" : ")",
               ok ? "PASS" : "FAIL");
        if (!ok) failures++;
    }

    /* 2. real-encoder seeds */
    if (seed_dir) {
        printf("=== seeds (%s) ===\n", seed_dir);
        char path[4096];
        for (int i = 0; i < 64; i++) {
            snprintf(path, sizeof(path), "%s/seed-%02d.jpg", seed_dir, i);
            FILE *f = fopen(path, "rb");
            if (!f) continue;
            fseek(f, 0, SEEK_END); long sz = ftell(f); fseek(f, 0, SEEK_SET);
            uint8_t *buf = malloc((size_t)sz);
            if (fread(buf, 1, (size_t)sz, f) != (size_t)sz) { fclose(f); free(buf); continue; }
            fclose(f);
            int pv = jpeg_prevalidate(buf, (int)sz);
            int r = decode_bytes(buf, (int)sz, 0);
            int ok = (pv == 1) && (r > 8);
            printf("seed-%02d.jpg (%ld o)  pv=%d  decode=%d  %s\n",
                   i, sz, pv, r, ok ? "PASS" : "FAIL");
            if (!ok) failures++;
            seeds[n_seeds] = buf; seed_len[n_seeds] = (int)sz; n_seeds++;
        }
        if (n_seeds == 0) { printf("no seeds found: FAIL\n"); failures++; }
    }

    /* synthetic bases join the mutation pool */
    static jb pool[3];
    pool[0].n = 0; base_gray(&pool[0]);
    pool[1].n = 0; base_color(&pool[1]);
    pool[2].n = 0; p_prog_dc_refine(&pool[2]);
    for (int i = 0; i < 3 && n_seeds < 64; i++) {
        seeds[n_seeds] = pool[i].b; seed_len[n_seeds] = pool[i].n; n_seeds++;
    }

    /* 3. mutation belt: pv==1 => decode never fires error_exit */
    printf("=== mutation belt (%ld iterations) ===\n", belt_iters);
    static uint8_t m[600000];
    long accepted = 0, rejected = 0, escapes = 0, strict_sampled = 0, strict_decodable = 0;
    for (long it = 0; it < belt_iters; it++) {
        int len;
        int kind = (int)(rng() % 4);
        int si = (int)(rng() % (uint64_t)n_seeds);
        memcpy(m, seeds[si], (size_t)seed_len[si]);
        len = seed_len[si];
        if (kind == 0) {                                  /* byte flips */
            int flips = 1 + (int)(rng() % 16);
            for (int f = 0; f < flips; f++)
                m[rng() % (uint64_t)len] ^= (uint8_t)(1 + (rng() % 255));
        } else if (kind == 1) {                           /* truncation */
            len = 2 + (int)(rng() % (uint64_t)(len - 1));
        } else if (kind == 2) {                           /* splice two seeds */
            int sj = (int)(rng() % (uint64_t)n_seeds);
            int cut = 2 + (int)(rng() % (uint64_t)(len - 1));
            int tail = (int)(rng() % (uint64_t)seed_len[sj]);
            int tlen = seed_len[sj] - tail;
            if (cut + tlen > (int)sizeof(m)) tlen = (int)sizeof(m) - cut;
            memcpy(m + cut, seeds[sj] + tail, (size_t)tlen);
            len = cut + tlen;
        } else {                                          /* garbage after SOI */
            len = 4 + (int)(rng() % 2000);
            for (int i = 0; i < len; i++) m[i] = (uint8_t)rng();
            m[0] = 0xFF; m[1] = 0xD8;
        }
        int pv = jpeg_prevalidate(m, len);
        if (pv) {
            accepted++;
            int r = decode_bytes(m, len, 0);
            if (r == DECODE_ERREXIT) {
                escapes++;
                char en[64];
                snprintf(en, sizeof(en), "escape-%ld.bin", escapes);
                FILE *f = fopen(en, "wb");
                if (f) { fwrite(m, 1, (size_t)len, f); fclose(f); }
                printf("ESCAPE %ld: it=%ld len=%d err=[%s] -> %s\n",
                       escapes, it, len, err_name(pv_last_err), en);
            }
        } else {
            rejected++;
            if (rng() % 4 == 0 && quick_pixels_ok(m, len)) {
                strict_sampled++;
                int r = decode_bytes(m, len, 1);
                if (r > 8) strict_decodable++;
            }
        }
    }
    printf("belt: %ld accepted, %ld rejected, %ld ESCAPES\n", accepted, rejected, escapes);
    printf("over-strictness sample: %ld/%ld pv-rejected mutants decode natively\n",
           strict_decodable, strict_sampled);
    if (escapes) failures += (int)escapes;

    printf(failures ? "\nRESULT: %d FAILURE(S)\n" : "\nRESULT: all green\n", failures);
    return failures ? 1 : 0;
}
