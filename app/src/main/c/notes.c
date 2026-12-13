#include <jni.h>

// Return UTF-16 name and body ranges in an efn template without its final }}.
// Pipes inside links and nested citation templates belong to the body.
JNIEXPORT jintArray JNICALL
Java_org_nsh07_wikireader_parser_NoteParameters_ranges(JNIEnv *env, jobject self, jstring text) {
    const jsize size = (*env)->GetStringLength(env, text);
    const jchar *s = (*env)->GetStringChars(env, text, NULL);
    if (!s) return NULL;
    jint ranges[4] = {0};
    int braces = 0, brackets = 0;
    jsize start = 6; // {{efn|
    for (jsize i = start; i <= size; ++i) {
        if (i < size) {
            if (s[i] == '{') ++braces;
            if (s[i] == '}' && braces) --braces;
            if (s[i] == '[') ++brackets;
            if (s[i] == ']' && brackets) --brackets;
            if (s[i] != '|' || braces || brackets) continue;
        }
        while (start < i && s[start] <= ' ') ++start;
        jsize end = i;
        while (end > start && s[end - 1] <= ' ') --end;
        jsize key = start;
        while (key < end && s[key] != '=') ++key;
        jsize value = key < end ? key + 1 : end;
        while (value < end && s[value] <= ' ') ++value;
        while (key > start && s[key - 1] <= ' ') --key;
        if (key - start == 4 && s[start] == 'n' && s[start+1] == 'a' &&
            s[start+2] == 'm' && s[start+3] == 'e' && key < end) {
            ranges[0] = value;
            ranges[1] = end;
        } else if (key - start == 1 && s[start] == '1' && key < end) {
            ranges[2] = value;
            ranges[3] = end;
        } else if (!ranges[3]) {
            ranges[2] = start;
            ranges[3] = end;
        }
        if (i == size) break;
        start = i + 1;
    }
    (*env)->ReleaseStringChars(env, text, s);
    jintArray result = (*env)->NewIntArray(env, 4);
    if (result) (*env)->SetIntArrayRegion(env, result, 0, 4, ranges);
    return result;
}
