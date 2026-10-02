#define _GNU_SOURCE
#include "package-request.h"
#include <assert.h>
#include <stdio.h>
#include <stdlib.h>

static int cases;
static void bad(const char *json) {
    struct package_request r;
    assert(package_request_parse(json, &r) != 0); cases++;
}
static struct package_request good(const char *json) {
    struct package_request r;
    assert(package_request_parse(json, &r) == 0); cases++;
    return r;
}
int main(int argc, char **argv) {
    const char *invalid[] = {
        "", "[]", "null", "true", "5", "{", "}", "{}{}", "{} junk", "{}\v",
        "{\"v\":5,}", "{\"v\":5 \"op\":\"get_tx\"}", "{\"v\" 5}", "{'v':5}",
        "{v:5}", "{/* hi */\"v\":5}", "{\"unknown\":1}", "{\"v\":5,\"v\":6}",
        "{\"op\":\"get_tx\",\"\\u006fp\":\"cancel\"}", "{\"id\":{\"op\":\"cancel\"}}",
        "{\"op\":[\"get_tx\"]}", "{\"id\":null}", "{\"id\":true}", "{\"id\":1}",
        "{\"id\":\"unterminated}", "{\"id\":\"raw\tcontrol\"}", "{\"id\":\"\\x20\"}",
        "{\"id\":\"\\u0000tail\"}", "{\"id\":\"\\ud800\"}", "{\"id\":\"\\udc00\"}",
        "{\"id\":\"\\ud800\\u0041\"}", "{\"id\":\"\\ud800x\"}", "{\"id\":\"\\u12\"}",
        "{\"id\":\"\\uZZZZ\"}", "{\"id\":\"\xc0\xaf\"}", "{\"v\":5.0}", "{\"v\":5e0}",
        "{\"v\":+5}", "{\"v\":05}", "{\"v\":-01}", "{\"v\":-}", "{\"v\":0x5}",
        "{\"v\":null}", "{\"v\":\"5\"}", "{\"v\":2147483648}", "{\"v\":-2147483649}",
        "{\"packages\":[]}", "{\"packages\":[\"foot\",]}", "{\"packages\":[1]}",
        "{\"packages\":[\"foot\" \"git\"]}", "{\"packages\":\"foot\"}", "{\"packages\":[[\"foot\"]]}",
        "{\"packages\":[\"foot\"] extra}", "{\"packages\":[\"foot\"}"
    };
    for (size_t i = 0; i < sizeof(invalid) / sizeof(invalid[0]); i++) bad(invalid[i]);
    good(" \t\r\n{} \t\r\n");
    struct package_request r = good("{\"\\u0076\":5,\"id\":\"id\",\"op\":\"get\\u005ftx\"}");
    int n; char out[96];
    assert(request_int_field(&r, "v", &n) == 0 && n == 5);
    assert(request_string_field(&r, "op", out, sizeof(out)) == 0 && !strcmp(out, "get_tx"));
    assert(request_string_field(&r, "op", out, 4) != 0);
    assert(request_int_field(&r, "offset", &n) != 0);
    r = good("{\"id\":\"中\\u6587\\ud83d\\ude42\\\"\\\\\\/\\b\\f\\n\\r\\t\"}");
    assert(!strcmp(r.text[RF_ID], "中文🙂\"\\/\b\f\n\r\t"));
    r = good("{\"offset\":-2147483648,\"generation\":2147483647,\"v\":-0}");
    assert(r.number[RF_OFFSET] == INT_MIN && r.number[RF_GENERATION] == INT_MAX && r.number[RF_V] == 0);
    r = good("{\"packages\":[\"f\\u006fot\",\"git\"]}");
    assert(r.package_count == 2 && !strcmp(r.packages[0], "foot") && !strcmp(r.packages[1], "git"));
    char many[2048] = "{\"packages\":[";
    for (int i = 0; i < 16; i++) strcat(many, i ? ",\"foot\"" : "\"foot\"");
    strcat(many, "]}"); r = good(many); assert(r.package_count == 16);
    many[strlen(many) - 2] = 0; strcat(many, ",\"git\"]}"); bad(many);
    char boundary[256];
    strcpy(boundary, "{\"id\":\""); memset(boundary + 7, 'x', 95); strcpy(boundary + 102, "\"}");
    r = good(boundary); assert(strlen(r.text[RF_ID]) == 95);
    boundary[102] = 'x'; strcpy(boundary + 103, "\"}"); bad(boundary);
    strcpy(boundary, "{\"packages\":[\""); size_t prefix = strlen(boundary);
    memset(boundary + prefix, 'x', 63); strcpy(boundary + prefix + 63, "\"]}");
    r = good(boundary); assert(strlen(r.packages[0]) == 63);
    boundary[prefix + 63] = 'x'; strcpy(boundary + prefix + 64, "\"]}"); bad(boundary);
    printf("request JSON: %d schema parser cases PASS\n", cases);
    if (argc == 2) {
        FILE *f = fopen(argv[1], "r"); assert(f);
        char *line = NULL; size_t capacity = 0; ssize_t bytes; int samples = 0;
        while ((bytes = getline(&line, &capacity, f)) >= 0) {
            assert(bytes >= 3 && (line[0] == '0' || line[0] == '1') && line[1] == '\t');
            if (line[bytes - 1] == '\n') line[bytes - 1] = 0;
            struct package_request parsed;
            int accepted = package_request_parse(line + 2, &parsed) == 0;
            assert(accepted == (line[0] == '1')); samples++;
        }
        assert(feof(f) && !ferror(f) && samples == 4000);
        free(line); assert(fclose(f) == 0);
        printf("request JSON: %d independent-reference corpus cases PASS\n", samples);
    } else assert(argc == 1);
    return 0;
}
