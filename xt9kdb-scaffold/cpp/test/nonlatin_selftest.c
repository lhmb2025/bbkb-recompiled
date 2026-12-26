/* nonlatin_selftest.c: swipes on keyboards whose letters are not a-z. The decoder must turn a swipe
 * into that keyboard's letters, the ranker must score its words, and Latin keyboards must keep
 * taking a-z only. Usage: nonlatin <assets/kdb dir> <reference/kdb_vkb dir>. Run by run_tests.sh.
 * -DDECODE_ONLY builds the part that needs no new function, to show it failing on older sources. */
#include "et9kdb.h"
#include "et9_context.h"
#include "kdb_internal.h"
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#ifndef XT9_CROSS_MIN_NONLATIN
#define XT9_CROSS_MIN_NONLATIN 6   /* older sources had one value */
#endif

static int g_fail;
#define CHECK(c, ...) do { if (!(c)) { g_fail++; printf("  FAIL: " __VA_ARGS__); printf("\n"); } } while (0)

static char g_ctx[8];   /* only a key for the loaded model: each keyboard replaces the one before */
static const ET9KdbLoaded* load(const char* dir, const char* name) {
    char path[512]; snprintf(path, sizeof path, "%s/%s", dir, name);
    FILE* f = fopen(path, "rb");
    if (!f) { printf("  FAIL: cannot open %s\n", path); g_fail++; return 0; }
    static unsigned char buf[200000]; size_t n = fread(buf, 1, sizeof buf, f); fclose(f);
    if (XT9KDB(Load_XmlKDB)(g_ctx, buf, (ET9U32)n) != ET9STATUS_NONE) {
        printf("  FAIL: cannot load %s\n", path); g_fail++; return 0;
    }
    return xt9kdb_model_for_ctx(g_ctx);
}

static int utf16(const char* s, ET9SYMB* out) {
    int n = 0;
    for (const unsigned char* p = (const unsigned char*)s; *p;) {
        if (*p < 0x80) out[n++] = *p++;
        else if (*p < 0xE0) { out[n++] = (ET9SYMB)(((p[0] & 0x1F) << 6) | (p[1] & 0x3F)); p += 2; }
        else { out[n++] = (ET9SYMB)(((p[0] & 0x0F) << 12) | ((p[1] & 0x3F) << 6) | (p[2] & 0x3F)); p += 3; }
    }
    return n;
}
/* own key, else a key with it as a long-press letter */
static const ET9KdbKey* key_of(const ET9KdbLoaded* m, ET9SYMB c) {
    for (int i = 0; i < m->keyCount; i++) if (m->keys[i].keyCode == c) return &m->keys[i];
    for (int i = 0; i < m->keyCount; i++)
        for (int j = 0; j < m->keys[i].codeCount; j++) if (m->keys[i].codes[j] == c) return &m->keys[i];
    return 0;
}
/* centre-to-centre swipe, 8 ms and about 12 px a sample, with a short stop on every letter */
static ET9U32 swipe(const ET9KdbLoaded* m, const char* word, Xt9DecPt* out) {
    ET9SYMB w[64]; int wn = utf16(word, w); ET9U32 n = 0;
    for (int i = 0; i < wn; i++) {
        const ET9KdbKey* k = key_of(m, w[i]);
        if (!k) { CHECK(0, "%s: letter %d is not on the keyboard", word, i); return 0; }
        if (n) {
            float x = out[n-1].x, y = out[n-1].y, dx = k->cx - x, dy = k->cy - y;
            int st = (int)(sqrtf(dx * dx + dy * dy) / 12.0f);
            for (int s = 1; s < st; s++) { out[n].x = x + dx * s / st; out[n].y = y + dy * s / st; n++; }
        }
        for (int s = 0; s < 3; s++) { out[n].x = k->cx; out[n].y = k->cy; n++; }
    }
    for (ET9U32 i = 0; i < n; i++) out[i].t = i * 8;
    return n;
}
static void params(const ET9KdbLoaded* m, Xt9DecParams* p) {   /* the live feed's settings */
    xt9kdb_decode_params_from_model(m, p, 1);
    p->feed_minimal = 1; p->cross_min = XT9_CROSS_MIN_NONLATIN;
}

/* The swipe decodes, starts on the word's first letter and has its last letter in the last set
 * (that set's top is the mean of the final cluster, which can sit on a neighbour). */
static void decodes(const char* kb, const ET9KdbLoaded* m, const char* word) {
    if (!m) return;
    static Xt9DecPt pts[2500]; Xt9DecPos pos[64]; Xt9DecParams p; params(m, &p);
    ET9U32 n = swipe(m, word, pts); if (!n) return;
    int np = xt9kdb_decode_gesture(pts, n, m, &p, pos, 64);
    CHECK(np > 0, "%s '%s': decode produced no positions", kb, word);
    if (np <= 0) return;
    ET9SYMB w[64]; int wn = utf16(word, w);
    CHECK(pos[0].symbs[0] == key_of(m, w[0])->keyCode, "%s '%s': starts on U+%04X", kb, word, pos[0].symbs[0]);
    int first = 0, last = 0;   /* a long-press first letter must be fed as itself */
    for (int j = 0; j < pos[0].nsymb; j++) first |= pos[0].symbs[j] == w[0];
    CHECK(first, "%s '%s': the first letter is not in the first set", kb, word);
    for (int j = 0; j < pos[np-1].nsymb; j++) last |= pos[np-1].symbs[j] == key_of(m, w[wn-1])->keyCode;
    CHECK(last, "%s '%s': the last letter is not in the last set", kb, word);
    for (int i = 0; i < np; i++) for (int j = 0; j < pos[i].nsymb; j++) {
        const ET9KdbKey* k = key_of(m, pos[i].symbs[j]);
        CHECK(k && k->type == 1, "%s '%s': U+%04X is not a letter key", kb, word, pos[i].symbs[j]);
    }
}
/* A keyboard whose candidate sets must stay as they were: a-z, or nothing at all. */
static void only_az(const char* kb, const ET9KdbLoaded* m, int expectAny) {
    if (!m) return;
    int any = 0;
    for (int x = 0; x < m->authoredWidth; x += 9) for (int y = 0; y < m->authoredHeight; y += 9) {
        ET9SYMB s[8]; ET9U8 f[8]; int n = xt9kdb_point_to_candidates(m, (float)x, (float)y, s, f, 8);
        any += n;
        for (int i = 0; i < n; i++) CHECK(s[i] >= 'a' && s[i] <= 'z', "%s: U+%04X in a set", kb, s[i]);
    }
    CHECK((any > 0) == expectAny, "%s: %d candidates", kb, any);
}

#ifndef DECODE_ONLY
/* The swiped word must beat every other word of the list. */
static void ranks_first(const char* kb, const ET9KdbLoaded* m, const char* const* words, int nw) {
    if (!m) return;
    static Xt9DecPt pts[2500]; Xt9DecParams p; params(m, &p);
    for (int t = 0; t < nw; t++) {
        ET9U32 n = swipe(m, words[t], pts); if (!n) continue;
        Xt9RankPath rp; xt9kdb_rank_prepare(&rp, m, &p, pts, n);
        int best = -1; float bs = 1e9f;
        for (int i = 0; i < nw; i++) {
            ET9SYMB w[64]; int wn = utf16(words[i], w);
            float s = xt9kdb_rank_score_symbols(&rp, w, wn, 0);
            if (s < bs) { bs = s; best = i; }
        }
        CHECK(best == t, "%s: swiped '%s', ranked '%s' first", kb, words[t], best < 0 ? "(none)" : words[best]);
    }
}
static void symbols(void) {
    static const char* const lower[][2] = { {"ПРИВЕТ","привет"}, {"ЁЇІЄҐ","ёїієґ"}, {"ΆΈΉΊΌΎΏΑΩ","άέήίόύώαω"},
        {"ӘҒҚҢӨҰҮҺ","әғқңөұүһ"}, {"ԱՖ","աֆ"}, {"AZaz","azaz"}, {"ӁӍ","ӂӎ"}, {"שלוםабв","שלוםабв"} };
    ET9SYMB a[64], b[64]; char u[XT9_GESTURE_WORD_MAX];
    for (size_t i = 0; i < sizeof lower / sizeof lower[0]; i++) {
        int an = utf16(lower[i][0], a), bn = utf16(lower[i][1], b);
        CHECK(xt9kdb_symbols_equal(a, an, b, bn), "lower case of %s", lower[i][0]);
        CHECK(xt9kdb_symbols_to_utf8(a, an, u, sizeof u) == (int)strlen(lower[i][0]) && !strcmp(u, lower[i][0]),
              "UTF-8 of %s gave %s", lower[i][0], u);
    }
    int an = utf16("Длинный", a), bn = utf16("длиный", b);
    CHECK(xt9kdb_symbols_double_expansion(a, an, b, bn), "one letter doubled");
    CHECK(!xt9kdb_symbols_double_expansion(b, bn, b, bn), "the echo itself is not a doubling");
    CHECK(!xt9kdb_symbols_double_expansion(a, 1, b, 0), "an empty echo");
    /* The longest word the ranker takes fits; a short buffer is cut between characters. */
    for (int i = 0; i < 63; i++) a[i] = 0x0E01;
    CHECK(xt9kdb_symbols_to_utf8(a, 63, u, sizeof u) == 189, "63 three-byte letters");
    CHECK(xt9kdb_symbols_to_utf8(a, 63, u, 8) == 6 && strlen(u) == 6, "cut between characters");
}
#endif

static void keyboard(const char* kb, const ET9KdbLoaded* m, const char* const* words, int nw) {
    for (int i = 0; i < nw; i++) decodes(kb, m, words[i]);
#ifndef DECODE_ONLY
    ranks_first(kb, m, words, nw);
#endif
}

int main(int argc, char** argv) {
    if (argc < 3) return 2;
    static const char* const RU[] = { "привет","спасибо","хорошо","сегодня","человек","время","работа","можно",
        "только","когда","сейчас","больше","завтра","деньги","город","почему","друг","очень","ещё","объект","ёлка" };
    static const char* const EL[] = { "καλημερα","ευχαριστω","σημερα","ελλαδα","νερο" };
    static const char* const HE[] = { "שלום","תודה","בוקר","מים" };
    static const char* const AR[] = { "شكرا","مرحبا","كتاب","اليوم" };
    keyboard("Russian", load(argv[1], "east_slavic_vkb.xml"), RU, (int)(sizeof RU / sizeof RU[0]));
    keyboard("Greek",   load(argv[2], "greek_vkb.xml"),       EL, (int)(sizeof EL / sizeof EL[0]));
    keyboard("Hebrew",  load(argv[1], "hebrew_vkb.xml"),      HE, (int)(sizeof HE / sizeof HE[0]));
    keyboard("Arabic",  load(argv[1], "arabic_vkb.xml"),      AR, (int)(sizeof AR / sizeof AR[0]));
    /* Umlauts and the like stay out of the sets; bopomofo decodes nothing, as before. */
    only_az("QWERTY",  load(argv[1], "qwerty_vkb.xml"), 1);
    only_az("Finnish", load(argv[1], "finnish_vkb.xml"), 1);
    only_az("Zhuyin",  load(argv[1], "chinese_zhuyin_vkb.xml"), 0);
#ifndef DECODE_ONLY
    symbols();
#endif
    printf("  %s: Cyrillic, Greek, Hebrew and Arabic swipes; Latin sets a-z only\n", g_fail ? "FAILED" : "OK");
    return g_fail ? 1 : 0;
}
