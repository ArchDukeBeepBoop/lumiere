/*
 * Where each finger's joints are, from the headset's own hand tracking.
 *
 * The Spatial SDK tells an app a hand's pinches and nothing else, so a closed hand looks the same as an open one. It
 * does hand over its OpenXR session, which can be asked for the 26 joints of each hand (XR_EXT_hand_tracking).
 *
 * There is no NDK here and so no headers: these are OpenXR's structures and numbers, for a 64-bit device. After a
 * change, run Scripts/fingers.sh.
 */

typedef int i32;
typedef unsigned int u32;
typedef long long i64;
typedef unsigned long long u64;

enum {
    REFERENCE_SPACE_CREATE_INFO = 37,
    HAND_TRACKER_CREATE_INFO = 1000051001,
    HAND_JOINTS_LOCATE_INFO = 1000051002,
    HAND_JOINT_LOCATIONS = 1000051003,
    SPACE_LOCAL = 2,
    JOINTS = 26,
    POSITION_VALID = 2,
};

typedef struct { float x, y, z, w; } Quaternion;
typedef struct { float x, y, z; } Vector;
typedef struct { Quaternion turn; Vector at; } Pose;
typedef struct { i32 type; const void *next; i32 space; Pose pose; } SpaceInfo;
typedef struct { i32 type; const void *next; i32 hand; i32 set; } TrackerInfo;
typedef struct { i32 type; const void *next; u64 space; i64 time; } LocateInfo;
typedef struct { u64 flags; Pose pose; float radius; } Joint;
typedef struct { i32 type; void *next; u32 active; u32 count; Joint *joints; } Located;

_Static_assert(sizeof(SpaceInfo) == 48 && sizeof(TrackerInfo) == 24 && sizeof(LocateInfo) == 32, "as OpenXR lays them out");
_Static_assert(sizeof(Joint) == 40 && sizeof(Located) == 32, "as OpenXR lays them out");

typedef i32 (*Find)(u64 instance, const char *name, void **function);
typedef i32 (*CreateSpace)(u64 session, const SpaceInfo *info, u64 *space);
typedef i32 (*CreateTracker)(u64 session, const TrackerInfo *info, u64 *tracker);
typedef i32 (*Locate)(u64 tracker, const LocateInfo *info, Located *out);

/* JNI's own table, by its published numbers. */
enum { SET_FLOAT_ARRAY_REGION = 213 };
typedef void (*SetFloats)(void *env, void *array, i32 from, i32 count, const float *values);

/* The source this was built from, which a test compares (FingersTest). */
__attribute__((used)) static const char source[] = "fingers.c " SOURCE;

#define TOLD __attribute__((visibility("default")))

static Locate locate;
static u64 space;
static u64 trackers[2];

/*
 * Follows both hands of a session: 0, or what OpenXR answered at the step that failed. What it makes here ends with the
 * session, so nothing is let go of.
 */
TOLD i32 Java_app_lumiere_android_spatial_Fingers_follow(void *env, void *self, i64 instance, i64 session, i64 find) {
    (void)env; (void)self;
    Find function = (Find)find;
    void *createSpace = 0, *createTracker = 0, *locateJoints = 0;
    locate = 0;
    i32 r = function((u64)instance, "xrCreateReferenceSpace", &createSpace);
    if (r < 0) return r;
    r = function((u64)instance, "xrCreateHandTrackerEXT", &createTracker);
    if (r < 0) return r;
    r = function((u64)instance, "xrLocateHandJointsEXT", &locateJoints);
    if (r < 0) return r;
    if (!createSpace || !createTracker || !locateJoints) return -1;

    SpaceInfo from = { REFERENCE_SPACE_CREATE_INFO, 0, SPACE_LOCAL, { { 0, 0, 0, 1 }, { 0, 0, 0 } } };
    r = ((CreateSpace)createSpace)((u64)session, &from, &space);
    if (r < 0) return r;
    for (i32 hand = 0; hand < 2; hand++) {
        TrackerInfo of = { HAND_TRACKER_CREATE_INFO, 0, hand + 1, 0 };
        r = ((CreateTracker)createTracker)((u64)session, &of, &trackers[hand]);
        if (r < 0) return r;
    }
    locate = (Locate)locateJoints;
    return 0;
}

/*
 * One hand's joints (0 the left, 1 the right) at a moment of the monotonic clock, x y z of each, into a float array of
 * 78. 1 when it is seen, 0 when it isn't, or what OpenXR answered.
 */
TOLD i32 Java_app_lumiere_android_spatial_Fingers_read(void *env, void *self, i32 hand, i64 time, void *out) {
    (void)self;
    if (!locate || hand < 0 || hand > 1) return 0;
    Joint joints[JOINTS];
    LocateInfo when = { HAND_JOINTS_LOCATE_INFO, 0, space, time };
    Located where = { HAND_JOINT_LOCATIONS, 0, 0, JOINTS, joints };
    i32 r = locate(trackers[hand], &when, &where);
    if (r < 0) return r;
    if (!where.active) return 0;
    float at[JOINTS * 3];
    for (i32 i = 0; i < JOINTS; i++) {
        if (!(joints[i].flags & POSITION_VALID)) return 0;
        at[i * 3] = joints[i].pose.at.x;
        at[i * 3 + 1] = joints[i].pose.at.y;
        at[i * 3 + 2] = joints[i].pose.at.z;
    }
    SetFloats set = (SetFloats)(*(void ***)env)[SET_FLOAT_ARRAY_REGION];
    set(env, out, 0, JOINTS * 3, at);
    return 1;
}
