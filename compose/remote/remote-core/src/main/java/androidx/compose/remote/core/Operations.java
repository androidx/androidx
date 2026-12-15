/*
 * Copyright (C) 2023 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package androidx.compose.remote.core;

import static androidx.compose.remote.core.RcProfiles.PROFILE_ANDROIDX;
import static androidx.compose.remote.core.RcProfiles.PROFILE_DEPRECATED;
import static androidx.compose.remote.core.RcProfiles.PROFILE_EXPERIMENTAL;
import static androidx.compose.remote.core.RcProfiles.PROFILE_WIDGETS;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.operations.AddMesh2D;
import androidx.compose.remote.core.operations.BinaryData;
import androidx.compose.remote.core.operations.BitmapData;
import androidx.compose.remote.core.operations.BitmapFontData;
import androidx.compose.remote.core.operations.BitmapTextMeasure;
import androidx.compose.remote.core.operations.ClickArea;
import androidx.compose.remote.core.operations.ClipPath;
import androidx.compose.remote.core.operations.ClipRect;
import androidx.compose.remote.core.operations.ColorAttribute;
import androidx.compose.remote.core.operations.ColorConstant;
import androidx.compose.remote.core.operations.ColorExpression;
import androidx.compose.remote.core.operations.ColorTheme;
import androidx.compose.remote.core.operations.ComponentValue;
import androidx.compose.remote.core.operations.ConditionalOperations;
import androidx.compose.remote.core.operations.DataDynamicListFloat;
import androidx.compose.remote.core.operations.DataListFloat;
import androidx.compose.remote.core.operations.DataListIds;
import androidx.compose.remote.core.operations.DataMapIds;
import androidx.compose.remote.core.operations.DataMapLookup;
import androidx.compose.remote.core.operations.DebugMessage;
import androidx.compose.remote.core.operations.DrawArc;
import androidx.compose.remote.core.operations.DrawBitmap;
import androidx.compose.remote.core.operations.DrawBitmapFontText;
import androidx.compose.remote.core.operations.DrawBitmapFontTextOnPath;
import androidx.compose.remote.core.operations.DrawBitmapInt;
import androidx.compose.remote.core.operations.DrawBitmapScaled;
import androidx.compose.remote.core.operations.DrawBitmapTextAnchored;
import androidx.compose.remote.core.operations.DrawCircle;
import androidx.compose.remote.core.operations.DrawContent;
import androidx.compose.remote.core.operations.DrawLine;
import androidx.compose.remote.core.operations.DrawMesh2D;
import androidx.compose.remote.core.operations.DrawOval;
import androidx.compose.remote.core.operations.DrawPath;
import androidx.compose.remote.core.operations.DrawRect;
import androidx.compose.remote.core.operations.DrawRoundRect;
import androidx.compose.remote.core.operations.DrawSector;
import androidx.compose.remote.core.operations.DrawText;
import androidx.compose.remote.core.operations.DrawTextAnchored;
import androidx.compose.remote.core.operations.DrawTextOnCircle;
import androidx.compose.remote.core.operations.DrawTextOnPath;
import androidx.compose.remote.core.operations.DrawToBitmap;
import androidx.compose.remote.core.operations.DrawTweenPath;
import androidx.compose.remote.core.operations.FloatConstant;
import androidx.compose.remote.core.operations.FloatExpression;
import androidx.compose.remote.core.operations.FloatFunctionCall;
import androidx.compose.remote.core.operations.FloatFunctionDefine;
import androidx.compose.remote.core.operations.FontData;
import androidx.compose.remote.core.operations.HapticFeedback;
import androidx.compose.remote.core.operations.Header;
import androidx.compose.remote.core.operations.IdLookup;
import androidx.compose.remote.core.operations.ImageAttribute;
import androidx.compose.remote.core.operations.IncludeReferencedOperations;
import androidx.compose.remote.core.operations.IntegerExpression;
import androidx.compose.remote.core.operations.MapRcDocVariables;
import androidx.compose.remote.core.operations.MatrixFromMesh2D;
import androidx.compose.remote.core.operations.MatrixFromPath;
import androidx.compose.remote.core.operations.MatrixRestore;
import androidx.compose.remote.core.operations.MatrixRotate;
import androidx.compose.remote.core.operations.MatrixSave;
import androidx.compose.remote.core.operations.MatrixScale;
import androidx.compose.remote.core.operations.MatrixSkew;
import androidx.compose.remote.core.operations.MatrixTranslate;
import androidx.compose.remote.core.operations.NamedVariable;
import androidx.compose.remote.core.operations.PaintData;
import androidx.compose.remote.core.operations.ParticlesCompare;
import androidx.compose.remote.core.operations.ParticlesCreate;
import androidx.compose.remote.core.operations.ParticlesLoop;
import androidx.compose.remote.core.operations.PathAppend;
import androidx.compose.remote.core.operations.PathCombine;
import androidx.compose.remote.core.operations.PathCreate;
import androidx.compose.remote.core.operations.PathData;
import androidx.compose.remote.core.operations.PathExpression;
import androidx.compose.remote.core.operations.PathTween;
import androidx.compose.remote.core.operations.PlaySound;
import androidx.compose.remote.core.operations.ReferencedOperations;
import androidx.compose.remote.core.operations.Rem;
import androidx.compose.remote.core.operations.RootContentBehavior;
import androidx.compose.remote.core.operations.RootContentDescription;
import androidx.compose.remote.core.operations.ShaderData;
import androidx.compose.remote.core.operations.Skip;
import androidx.compose.remote.core.operations.SoundData;
import androidx.compose.remote.core.operations.SoundExpression;
import androidx.compose.remote.core.operations.TextAttribute;
import androidx.compose.remote.core.operations.TextData;
import androidx.compose.remote.core.operations.TextFromFloat;
import androidx.compose.remote.core.operations.TextLength;
import androidx.compose.remote.core.operations.TextLookup;
import androidx.compose.remote.core.operations.TextLookupInt;
import androidx.compose.remote.core.operations.TextMeasure;
import androidx.compose.remote.core.operations.TextMerge;
import androidx.compose.remote.core.operations.TextSubtext;
import androidx.compose.remote.core.operations.TextTransform;
import androidx.compose.remote.core.operations.Theme;
import androidx.compose.remote.core.operations.TimeAttribute;
import androidx.compose.remote.core.operations.TouchExpression;
import androidx.compose.remote.core.operations.TouchExpressionOperation2;
import androidx.compose.remote.core.operations.UpdateDynamicFloatList;
import androidx.compose.remote.core.operations.VectorExpression;
import androidx.compose.remote.core.operations.WakeIn;
import androidx.compose.remote.core.operations.d3.DefineMesh3D;
import androidx.compose.remote.core.operations.d3.DrawMesh3D;
import androidx.compose.remote.core.operations.d3.Matrix3DOp;
import androidx.compose.remote.core.operations.d3.MeshExpression3D;
import androidx.compose.remote.core.operations.d3.MeshPrimitive;
import androidx.compose.remote.core.operations.d3.Paint3DState;
import androidx.compose.remote.core.operations.d3.SetCamera3D;
import androidx.compose.remote.core.operations.d3.SetLights3D;
import androidx.compose.remote.core.operations.d3.SetTexture3D;
import androidx.compose.remote.core.operations.layout.CanvasContent;
import androidx.compose.remote.core.operations.layout.CanvasOperations;
import androidx.compose.remote.core.operations.layout.ClickModifierOperation;
import androidx.compose.remote.core.operations.layout.ClickModifierOperation2;
import androidx.compose.remote.core.operations.layout.ComponentStart;
import androidx.compose.remote.core.operations.layout.ContainerEnd;
import androidx.compose.remote.core.operations.layout.ImpulseOperation;
import androidx.compose.remote.core.operations.layout.ImpulseProcess;
import androidx.compose.remote.core.operations.layout.LayoutComponentContent;
import androidx.compose.remote.core.operations.layout.LoopOperation;
import androidx.compose.remote.core.operations.layout.MultiClickModifier;
import androidx.compose.remote.core.operations.layout.MultiClickModifierOperation2;
import androidx.compose.remote.core.operations.layout.PropertyBundleListenerOperation;
import androidx.compose.remote.core.operations.layout.PropertyBundleLookupOperation;
import androidx.compose.remote.core.operations.layout.PropertyBundleModifierOperation;
import androidx.compose.remote.core.operations.layout.RootLayoutComponent;
import androidx.compose.remote.core.operations.layout.TouchCancelModifierOperation;
import androidx.compose.remote.core.operations.layout.TouchCancelModifierOperation2;
import androidx.compose.remote.core.operations.layout.TouchDownModifierOperation;
import androidx.compose.remote.core.operations.layout.TouchDownModifierOperation2;
import androidx.compose.remote.core.operations.layout.TouchUpModifierOperation;
import androidx.compose.remote.core.operations.layout.TouchUpModifierOperation2;
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec;
import androidx.compose.remote.core.operations.layout.managers.BoxLayout;
import androidx.compose.remote.core.operations.layout.managers.CanvasLayout;
import androidx.compose.remote.core.operations.layout.managers.CollapsibleColumnLayout;
import androidx.compose.remote.core.operations.layout.managers.CollapsibleRowLayout;
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout;
import androidx.compose.remote.core.operations.layout.managers.CoreText;
import androidx.compose.remote.core.operations.layout.managers.Custom;
import androidx.compose.remote.core.operations.layout.managers.FitBoxLayout;
import androidx.compose.remote.core.operations.layout.managers.FlowLayout;
import androidx.compose.remote.core.operations.layout.managers.ImageLayout;
import androidx.compose.remote.core.operations.layout.managers.RcDocLayout;
import androidx.compose.remote.core.operations.layout.managers.RowLayout;
import androidx.compose.remote.core.operations.layout.managers.StateLayout;
import androidx.compose.remote.core.operations.layout.managers.TextInputLayout;
import androidx.compose.remote.core.operations.layout.managers.TextLayout;
import androidx.compose.remote.core.operations.layout.managers.TextStyle;
import androidx.compose.remote.core.operations.layout.modifiers.AlignByModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.BackgroundModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.BorderModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ClipPathModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ClipRectModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.CollapsiblePriorityModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ComponentVisibilityOperation;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.DrawContentOperation;
import androidx.compose.remote.core.operations.layout.modifiers.EventHandlerModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation;
import androidx.compose.remote.core.operations.layout.modifiers.GraphicsLayerModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.HeightInModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.HostActionMetadataOperation;
import androidx.compose.remote.core.operations.layout.modifiers.HostActionOperation;
import androidx.compose.remote.core.operations.layout.modifiers.HostNamedActionOperation;
import androidx.compose.remote.core.operations.layout.modifiers.LayoutComputeOperation;
import androidx.compose.remote.core.operations.layout.modifiers.MarqueeModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.OffsetModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.RippleModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.RippleModifierOperation2;
import androidx.compose.remote.core.operations.layout.modifiers.RoundedClipRectModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.RunActionOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation2;
import androidx.compose.remote.core.operations.layout.modifiers.ValueFloatChangeActionOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ValueFloatExpressionChangeActionOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ValueIntegerChangeActionOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ValueIntegerExpressionChangeActionOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ValueStringChangeActionOperation;
import androidx.compose.remote.core.operations.layout.modifiers.WidthInModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.ZIndexModifierOperation;
import androidx.compose.remote.core.operations.loom.PatternArgument;
import androidx.compose.remote.core.operations.loom.PatternBlock;
import androidx.compose.remote.core.operations.loom.PatternDefine;
import androidx.compose.remote.core.operations.loom.PatternForEach;
import androidx.compose.remote.core.operations.loom.PatternInflation;
import androidx.compose.remote.core.operations.matrix.MatrixConstant;
import androidx.compose.remote.core.operations.matrix.MatrixExpression;
import androidx.compose.remote.core.operations.matrix.MatrixVectorMath;
import androidx.compose.remote.core.operations.utilities.IntMap;
import androidx.compose.remote.core.semantics.CoreSemantics;
import androidx.compose.remote.core.types.BooleanConstant;
import androidx.compose.remote.core.types.IntegerConstant;
import androidx.compose.remote.core.types.LongConstant;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Set;

/** List of operations supported in a RemoteCompose document */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class Operations {

    private Operations() {
    }

    // -------------------------------------- //
    // Protocol
    // -------------------------------------- //
    public static final int HEADER = 0;
    // Opcode 119 (0x77) is reserved: it is the marker byte that starts a compressed document's
    // operations (see Header#COMPRESSED_STREAM_MARKER), so players that can't decompress stop on
    // an unknown operation instead of misreading the document.
    public static final int LOAD_BITMAP = 4;
    public static final int THEME = 63;
    public static final int CLICK_AREA = 64;
    public static final int ROOT_CONTENT_BEHAVIOR = 65;
    public static final int ROOT_CONTENT_DESCRIPTION = 103;
    // TODO reorder before submitting
    public static final int ACCESSIBILITY_SEMANTICS = 250;

    // Reserve some opcodes for future extension
    public static final int EXTENDED_OPCODE = 255;
    public static final int EXTENSION_RANGE_RESERVED_1 = 254;
    public static final int EXTENSION_RANGE_RESERVED_2 = 253;
    public static final int EXTENSION_RANGE_RESERVED_3 = 252;
    public static final int EXTENSION_RANGE_RESERVED_4 = 251;

    // -------------------------------------- //
    // Draw commands
    // -------------------------------------- //
    public static final int DRAW_BITMAP = 44;
    public static final int DRAW_BITMAP_INT = 66;
    public static final int DATA_BITMAP = 101;
    public static final int DATA_SHADER = 45;
    public static final int DATA_TEXT = 102;
    public static final int DATA_BITMAP_FONT = 167;

    // -------------------------------------- //
    public static final int CLIP_PATH = 38;
    public static final int CLIP_RECT = 39;
    public static final int PAINT_VALUES = 40;
    public static final int DRAW_RECT = 42;
    public static final int DRAW_BITMAP_FONT_TEXT_RUN = 48;
    public static final int DRAW_BITMAP_FONT_TEXT_RUN_ON_PATH = 49;
    public static final int DRAW_TEXT_RUN = 43;
    public static final int DRAW_CIRCLE = 46;
    public static final int DRAW_LINE = 47;
    public static final int DRAW_ROUND_RECT = 51;
    public static final int DRAW_SECTOR = 52;
    public static final int DRAW_TEXT_ON_PATH = 53;
    public static final int DRAW_TEXT_ON_CIRCLE = 57;
    public static final int DRAW_OVAL = 56;
    public static final int DATA_PATH = 123;
    public static final int DRAW_PATH = 124;
    public static final int DRAW_TWEEN_PATH = 125;

    // --- 2D vertex mesh family -------------------------------------------------
    // Deliberately separate from and independent of 3D
    public static final int ADD_MESH_2D = 104;
    public static final int DRAW_MESH_2D = 105;
    public static final int MATRIX_FROM_MESH_2D = 106;
    public static final int DRAW_CONTENT = 139;
    public static final int MATRIX_SCALE = 126;
    public static final int MATRIX_TRANSLATE = 127;
    public static final int MATRIX_SKEW = 128;
    public static final int MATRIX_ROTATE = 129;
    public static final int MATRIX_SAVE = 130;
    public static final int MATRIX_RESTORE = 131;
    public static final int MATRIX_SET = 132;
    public static final int DATA_FLOAT = 80;
    public static final int ANIMATED_FLOAT = 81;
    public static final int DRAW_TEXT_ANCHOR = 133;
    public static final int COLOR_EXPRESSIONS = 134;
    public static final int TEXT_FROM_FLOAT = 135;
    public static final int TEXT_MERGE = 136;
    public static final int NAMED_VARIABLE = 137;
    public static final int COLOR_CONSTANT = 138;
    public static final int DATA_INT = 140;
    public static final int REFERENCED_OPERATIONS = 142;
    public static final int DATA_BOOLEAN = 143;
    public static final int INTEGER_EXPRESSION = 144;
    public static final int ID_MAP = 145;
    public static final int ID_LIST = 146;
    public static final int FLOAT_LIST = 147;
    public static final int DATA_LONG = 148;
    public static final int DYNAMIC_FLOAT_LIST = 197;
    public static final int UPDATE_DYNAMIC_FLOAT_LIST = 198;
    public static final int DRAW_BITMAP_SCALED = 149;
    public static final int TEXT_LOOKUP = 151;
    public static final int DRAW_ARC = 152;
    public static final int TEXT_LOOKUP_INT = 153;
    public static final int DATA_MAP_LOOKUP = 154;
    public static final int TEXT_MEASURE = 155;
    public static final int TEXT_LENGTH = 156;
    public static final int TOUCH_EXPRESSION = 157;
    public static final int PATH_TWEEN = 158;
    public static final int PATH_CREATE = 159;
    public static final int PATH_ADD = 160;
    public static final int PARTICLE_DEFINE = 161;
    public static final int PARTICLE_PROCESS = 162;
    public static final int PARTICLE_LOOP = 163;
    public static final int IMPULSE_START = 164;
    public static final int IMPULSE_PROCESS = 165;
    public static final int FUNCTION_CALL = 166;
    public static final int FUNCTION_DEFINE = 168;
    public static final int ATTRIBUTE_TEXT = 170;
    public static final int ATTRIBUTE_IMAGE = 171;
    public static final int ATTRIBUTE_TIME = 172;
    public static final int CANVAS_OPERATIONS = 173;
    public static final int MODIFIER_DRAW_CONTENT = 174;
    public static final int PATH_COMBINE = 175;
    public static final int HAPTIC_FEEDBACK = 177;
    public static final int CONDITIONAL_OPERATIONS = 178;
    public static final int DEBUG_MESSAGE = 179;
    public static final int ATTRIBUTE_COLOR = 180;
    public static final int MATRIX_FROM_PATH = 181;
    public static final int TEXT_SUBTEXT = 182;
    public static final int BITMAP_TEXT_MEASURE = 183;
    public static final int DRAW_BITMAP_TEXT_ANCHORED = 184;
    public static final int REM = 185;
    public static final int MATRIX_CONSTANT = 186;
    public static final int MATRIX_EXPRESSION = 187;
    public static final int MATRIX_VECTOR_MATH = 188;
    public static final int DATA_FONT = 189;
    public static final int DRAW_TO_BITMAP = 190;
    public static final int DATA_SOUND = 169;
    public static final int SOUND_EXPRESSION = 206;
    public static final int PLAY_SOUND = 141;
    public static final int WAKE_IN = 191;
    public static final int ID_LOOKUP = 192;
    public static final int PATH_EXPRESSION = 193;
    public static final int PARTICLE_COMPARE = 194;
    public static final int UPDATE = 195; // TODO
    public static final int COLOR_THEME = 196;
    public static final int TEXT_TRANSFORM = 199;
    public static final int INCLUDE_REFERENCED_OPERATIONS = 245;
    public static final int MACRO_DEFINE = 246;
    public static final int MACRO_CALL = 247;
    public static final int MACRO_ARGUMENT = 248;
    public static final int MACRO_BLOCK = 249;
    public static final int MACRO_FOR_EACH = 244;

    // -------------------------------------- //
    // Layout commands
    // -------------------------------------- //

    // -------------------------------------- //
    // 3D commands (see remote-core/doc/PROTOCOL_3D.md)
    // -------------------------------------- //
    public static final int DEFINE_MESH_3D = 110;
    public static final int SET_CAMERA_3D = 111;
    public static final int MATRIX_3D_OP = 112;
    public static final int DRAW_MESH_3D = 113;
    public static final int PAINT_3D_STATE = 114; // clear-depth / material / depth-bias (sub-op)
    public static final int SET_LIGHTS_3D = 115; // whole light set in one op
    public static final int VECTOR_EXPRESSION = 116; // vec2/3/4-valued expression, scatters to ids
    public static final int MESH_EXPRESSION_3D = 117;
    public static final int SET_TEXTURE_3D = 118;
    public static final int MESH_PRIMITIVE_3D = 120;

    // support embedded doc
    public static final int LAYOUT_RC_DOC = 121;
    public static final int MAP_RC_DOC_VARIABLES = 122;
    public static final int BINARY_DATA = 41;

    public static final int LAYOUT_ROOT = 200;
    public static final int LAYOUT_CONTENT = 201;
    public static final int LAYOUT_BOX = 202;
    public static final int LAYOUT_FIT_BOX = 176;
    public static final int LAYOUT_ROW = 203;
    public static final int LAYOUT_COLLAPSIBLE_ROW = 230;
    public static final int LAYOUT_FLOW = 240;
    public static final int LAYOUT_TEXT_INPUT = 60;
    public static final int LAYOUT_COLUMN = 204;
    public static final int LAYOUT_COLLAPSIBLE_COLUMN = 233;
    public static final int LAYOUT_CANVAS = 205;
    public static final int LAYOUT_CANVAS_CONTENT = 207;
    public static final int LAYOUT_TEXT = 208;
    public static final int CORE_TEXT = 239;
    public static final int TEXT_STYLE = 242;
    public static final int MODIFIER_DIMENSION_CONSTRAINTS = 243;
    public static final int LAYOUT_STATE = 217;
    public static final int LAYOUT_CUSTOM = 93;

    public static final int LAYOUT_IMAGE = 234;

    public static final int COMPONENT_START = 2;

    public static final int MODIFIER_WIDTH = 16;
    public static final int MODIFIER_HEIGHT = 67;
    public static final int MODIFIER_WIDTH_IN = 231;
    public static final int MODIFIER_HEIGHT_IN = 232;
    public static final int MODIFIER_COLLAPSIBLE_PRIORITY = 235;
    public static final int MODIFIER_BACKGROUND = 55;
    public static final int MODIFIER_BORDER = 107;
    public static final int MODIFIER_PADDING = 58;
    public static final int MODIFIER_CLIP_RECT = 108;
    public static final int MODIFIER_ROUNDED_CLIP_RECT = 54;
    public static final int MODIFIER_CLIP_PATH = 109;

    public static final int MODIFIER_CLICK = 59;
    public static final int MODIFIER_MULTI_CLICK = 83;
    public static final int MODIFIER_TOUCH_DOWN = 219;
    public static final int MODIFIER_TOUCH_UP = 220;
    public static final int MODIFIER_TOUCH_CANCEL = 225;
    public static final int MODIFIER_PROPERTY_BUNDLE = 95;
    public static final int PROPERTY_BUNDLE_LOOKUP = 96;
    public static final int PROPERTY_BUNDLE_LISTENER = 98;
    public static final int MODIFIER_EVENT_HANDLER = 100;

    public static final int CONTAINER_END = 214;

    public static final int MODIFIER_OFFSET = 221;
    public static final int MODIFIER_ZINDEX = 223;
    public static final int MODIFIER_GRAPHICS_LAYER = 224;
    public static final int MODIFIER_SCROLL = 226;
    public static final int MODIFIER_MARQUEE = 228;
    public static final int MODIFIER_RIPPLE = 229;
    public static final int MODIFIER_ALIGN_BY = 237;

    public static final int LOOP_START = 215;

    public static final int MODIFIER_VISIBILITY = 211;
    public static final int HOST_ACTION = 209;
    public static final int HOST_METADATA_ACTION = 216;
    public static final int HOST_NAMED_ACTION = 210;
    public static final int RUN_ACTION = 236;
    public static final int LAYOUT_COMPUTE = 238;

    public static final int VALUE_INTEGER_CHANGE_ACTION = 212;
    public static final int VALUE_STRING_CHANGE_ACTION = 213;
    public static final int VALUE_INTEGER_EXPRESSION_CHANGE_ACTION = 218;
    public static final int VALUE_FLOAT_CHANGE_ACTION = 222;
    public static final int VALUE_FLOAT_EXPRESSION_CHANGE_ACTION = 227;
    public static final int FOCUS_ACTION = 84;

    public static final int ANIMATION_SPEC = 14;

    public static final int COMPONENT_VALUE = 150;
    public static final int SKIP = 241;

    // -------------------------------------- //
    // Profiles management
    // -------------------------------------- //

    static UniqueIntMap<CompanionOperation> sMapV6;

    /**
     * The v7 operation maps built so far, one per combination of document settings (currently the
     * profile mask). Each entry maps opcodes to readers; see {@link #getOperationsV7(int)}.
     */
    static HashMap<Integer, UniqueIntMap<CompanionOperation>> sMapV7Cache;

    static UniqueIntMap<CompanionOperation> sAllOperationsV7;

    // Profiles are sets of opcodes layered on top of the v7 baseline. The readers for these
    // opcodes come from getAllKnownOperations(7).

    /** Operations of the AndroidX profile. */
    private static final int[] PROFILE_ANDROIDX_OPS = {
        MATRIX_FROM_PATH,
        TEXT_SUBTEXT,
        BITMAP_TEXT_MEASURE,
        DRAW_BITMAP_FONT_TEXT_RUN_ON_PATH,
        DRAW_BITMAP_TEXT_ANCHORED,
        DATA_SHADER,
        DATA_FONT,
        DRAW_TO_BITMAP,
        WAKE_IN,
        ID_LOOKUP,
        PATH_EXPRESSION,
        PARTICLE_COMPARE,
        DYNAMIC_FLOAT_LIST,
        UPDATE_DYNAMIC_FLOAT_LIST,
        SKIP,
        CORE_TEXT,
        TEXT_STYLE,
        TEXT_TRANSFORM,
        COLOR_THEME,
        MODIFIER_ALIGN_BY,
    };

    /** Experimental operations of the AndroidX profile. */
    private static final int[] PROFILE_ANDROIDX_EXPERIMENTAL_OPS = {
        LAYOUT_COMPUTE,
        LAYOUT_TEXT_INPUT,
        LAYOUT_FLOW,
        MODIFIER_MULTI_CLICK,
        MODIFIER_CLIP_PATH,
        MODIFIER_DIMENSION_CONSTRAINTS,
        REFERENCED_OPERATIONS,
        INCLUDE_REFERENCED_OPERATIONS,
        MACRO_DEFINE,
        MACRO_CALL,
        MACRO_ARGUMENT,
        MACRO_BLOCK,
        MACRO_FOR_EACH,
        LAYOUT_CUSTOM,
        DATA_SOUND,
        SOUND_EXPRESSION,
        PLAY_SOUND,
        MODIFIER_PROPERTY_BUNDLE,
        PROPERTY_BUNDLE_LOOKUP,
        PROPERTY_BUNDLE_LISTENER,
        MODIFIER_EVENT_HANDLER,
        FOCUS_ACTION,
        ADD_MESH_2D,
        DRAW_MESH_2D,
        MATRIX_FROM_MESH_2D,
        LAYOUT_RC_DOC,
        MAP_RC_DOC_VARIABLES,
        BINARY_DATA,
        // 3D
        DEFINE_MESH_3D,
        SET_CAMERA_3D,
        MATRIX_3D_OP,
        DRAW_MESH_3D,
        PAINT_3D_STATE,
        SET_LIGHTS_3D,
        MESH_EXPRESSION_3D,
        SET_TEXTURE_3D,
        MESH_PRIMITIVE_3D,
        VECTOR_EXPRESSION,
    };

    /** Deprecated operations of the AndroidX profile. */
    private static final int[] PROFILE_ANDROIDX_DEPRECATED_OPS = {ROOT_CONTENT_BEHAVIOR};

    /** Operations of the Widgets profile. */
    private static final int[] PROFILE_WIDGETS_OPS = {
        MATRIX_FROM_PATH,
        TEXT_SUBTEXT,
        BITMAP_TEXT_MEASURE,
        DRAW_BITMAP_FONT_TEXT_RUN_ON_PATH,
        DRAW_BITMAP_TEXT_ANCHORED,
        DRAW_TO_BITMAP,
        WAKE_IN,
        ID_LOOKUP,
        PATH_EXPRESSION,
        PARTICLE_COMPARE,
        DYNAMIC_FLOAT_LIST,
        UPDATE_DYNAMIC_FLOAT_LIST,
        SKIP,
        CORE_TEXT,
        TEXT_STYLE,
        TEXT_TRANSFORM,
        COLOR_THEME,
        MODIFIER_ALIGN_BY,
    };

    /** Experimental operations of the Widgets profile. */
    private static final int[] PROFILE_WIDGETS_EXPERIMENTAL_OPS = {
        LAYOUT_COMPUTE,
        LAYOUT_FLOW,
        MODIFIER_MULTI_CLICK,
        MODIFIER_CLIP_PATH,
        MODIFIER_DIMENSION_CONSTRAINTS,
        REFERENCED_OPERATIONS,
        INCLUDE_REFERENCED_OPERATIONS,
        MACRO_DEFINE,
        MACRO_CALL,
        MACRO_ARGUMENT,
        MACRO_BLOCK,
        MACRO_FOR_EACH,
        DATA_SOUND,
        SOUND_EXPRESSION,
        PLAY_SOUND,
        ADD_MESH_2D,
        DRAW_MESH_2D,
        MATRIX_FROM_MESH_2D,
        LAYOUT_RC_DOC,
        MAP_RC_DOC_VARIABLES,
        BINARY_DATA,
        // 3D
        DEFINE_MESH_3D,
        SET_CAMERA_3D,
        MATRIX_3D_OP,
        DRAW_MESH_3D,
        PAINT_3D_STATE,
        SET_LIGHTS_3D,
        MESH_EXPRESSION_3D,
        SET_TEXTURE_3D,
        MESH_PRIMITIVE_3D,
        VECTOR_EXPRESSION,
    };

    /** Deprecated operations of the Widgets profile. */
    private static final int[] PROFILE_WIDGETS_DEPRECATED_OPS = {ROOT_CONTENT_BEHAVIOR};

    private static final Object sLock = new Object();

    /** Returns true if the operation exists for the given api level */
    public static boolean valid(int opId, int apiLevel, int profiles) {
        synchronized (sLock) {
            switch (apiLevel) {
                case 6:
                    if (sMapV6 == null) {
                        sMapV6 = createMapV6();
                    }
                    return sMapV6.get(opId) != null;
                default: // 7 and above
                    return getOperationsV7(profiles).get(opId) != null;
            }
        }
    }

    /** Returns the companion operation reader for a given operation ID and API level. */
    public static @Nullable CompanionOperation getOperation(int apiLevel, int opId) {
        UniqueIntMap<CompanionOperation> map = getAllKnownOperations(apiLevel);
        return map != null ? map.get(opId) : null;
    }

    /** Returns a map of all known operations across all profiles for the given api level */
    public static @Nullable UniqueIntMap<CompanionOperation> getAllKnownOperations(int apiLevel) {
        synchronized (sLock) {
            if (apiLevel <= 6) {
                if (sMapV6 == null) {
                    sMapV6 = createMapV6();
                }
                return sMapV6;
            }
            // API level 7 and above
            if (sAllOperationsV7 == null) {
                sAllOperationsV7 = new UniqueIntMap<>();
                populateBaselineV7Operations(sAllOperationsV7);

                // Profile operations (all profiles).
                sAllOperationsV7.put(MATRIX_FROM_PATH, MatrixFromPath::read);
                sAllOperationsV7.put(TEXT_SUBTEXT, TextSubtext::read);
                sAllOperationsV7.put(BITMAP_TEXT_MEASURE, BitmapTextMeasure::read);
                sAllOperationsV7.put(
                        DRAW_BITMAP_FONT_TEXT_RUN_ON_PATH, DrawBitmapFontTextOnPath::read);
                sAllOperationsV7.put(DRAW_BITMAP_TEXT_ANCHORED, DrawBitmapTextAnchored::read);
                sAllOperationsV7.put(DRAW_TEXT_ON_CIRCLE, DrawTextOnCircle::read);
                sAllOperationsV7.put(DATA_SHADER, ShaderData::read);
                sAllOperationsV7.put(DATA_FONT, FontData::read);
                sAllOperationsV7.put(DRAW_TO_BITMAP, DrawToBitmap::read);
                sAllOperationsV7.put(WAKE_IN, WakeIn::read);
                sAllOperationsV7.put(ID_LOOKUP, IdLookup::read);
                sAllOperationsV7.put(PATH_EXPRESSION, PathExpression::read);
                sAllOperationsV7.put(PARTICLE_COMPARE, ParticlesCompare::read);
                sAllOperationsV7.put(DYNAMIC_FLOAT_LIST, DataDynamicListFloat::read);
                sAllOperationsV7.put(UPDATE_DYNAMIC_FLOAT_LIST, UpdateDynamicFloatList::read);
                sAllOperationsV7.put(SKIP, Skip::read);
                sAllOperationsV7.put(CORE_TEXT, CoreText::read);
                sAllOperationsV7.put(TEXT_STYLE, TextStyle::read);
                sAllOperationsV7.put(TEXT_TRANSFORM, TextTransform::read);
                sAllOperationsV7.put(COLOR_THEME, ColorTheme::read);

                sAllOperationsV7.put(MODIFIER_ALIGN_BY, AlignByModifierOperation::read);
                sAllOperationsV7.put(LAYOUT_COMPUTE, LayoutComputeOperation::read);
                sAllOperationsV7.put(LAYOUT_FLOW, FlowLayout::read);
                sAllOperationsV7.put(MODIFIER_MULTI_CLICK, MultiClickModifier::read);
                sAllOperationsV7.put(MODIFIER_CLIP_PATH, ClipPathModifierOperation::read);
                sAllOperationsV7.put(
                        MODIFIER_DIMENSION_CONSTRAINTS,
                        DimensionConstraintsModifierOperation::read);
                sAllOperationsV7.put(REFERENCED_OPERATIONS, ReferencedOperations::read);
                sAllOperationsV7.put(
                        INCLUDE_REFERENCED_OPERATIONS, IncludeReferencedOperations::read);

                sAllOperationsV7.put(MACRO_DEFINE, PatternDefine::read);
                sAllOperationsV7.put(MACRO_CALL, PatternInflation::read);
                sAllOperationsV7.put(MACRO_ARGUMENT, PatternArgument::read);
                sAllOperationsV7.put(MACRO_BLOCK, PatternBlock::read);
                sAllOperationsV7.put(MACRO_FOR_EACH, PatternForEach::read);
                sAllOperationsV7.put(LAYOUT_CUSTOM, Custom::read);
                sAllOperationsV7.put(LAYOUT_TEXT_INPUT, TextInputLayout::read);
                sAllOperationsV7.put(DATA_SOUND, SoundData::read);
                sAllOperationsV7.put(SOUND_EXPRESSION, SoundExpression::read);
                sAllOperationsV7.put(PLAY_SOUND, PlaySound::read);
                sAllOperationsV7.put(
                        MODIFIER_PROPERTY_BUNDLE, PropertyBundleModifierOperation::read);
                sAllOperationsV7.put(
                        PROPERTY_BUNDLE_LOOKUP, PropertyBundleLookupOperation::read);
                sAllOperationsV7.put(
                        PROPERTY_BUNDLE_LISTENER, PropertyBundleListenerOperation::read);
                sAllOperationsV7.put(MODIFIER_EVENT_HANDLER, EventHandlerModifierOperation::read);
                sAllOperationsV7.put(FOCUS_ACTION, FocusActionOperation::read);
                sAllOperationsV7.put(ADD_MESH_2D, AddMesh2D::read);
                sAllOperationsV7.put(DRAW_MESH_2D, DrawMesh2D::read);
                sAllOperationsV7.put(MATRIX_FROM_MESH_2D, MatrixFromMesh2D::read);
                sAllOperationsV7.put(LAYOUT_RC_DOC, RcDocLayout::read);
                sAllOperationsV7.put(MAP_RC_DOC_VARIABLES, MapRcDocVariables::read);
                sAllOperationsV7.put(BINARY_DATA, BinaryData::read);
                // 3D
                sAllOperationsV7.put(DEFINE_MESH_3D, DefineMesh3D::read);
                sAllOperationsV7.put(SET_CAMERA_3D, SetCamera3D::read);
                sAllOperationsV7.put(MATRIX_3D_OP, Matrix3DOp::read);
                sAllOperationsV7.put(DRAW_MESH_3D, DrawMesh3D::read);
                sAllOperationsV7.put(PAINT_3D_STATE, Paint3DState::read);
                sAllOperationsV7.put(SET_LIGHTS_3D, SetLights3D::read);
                sAllOperationsV7.put(MESH_EXPRESSION_3D, MeshExpression3D::read);
                sAllOperationsV7.put(SET_TEXTURE_3D, SetTexture3D::read);
                sAllOperationsV7.put(MESH_PRIMITIVE_3D, MeshPrimitive::read);
                sAllOperationsV7.put(VECTOR_EXPRESSION, VectorExpression::read);

                sAllOperationsV7.put(ROOT_CONTENT_BEHAVIOR, RootContentBehavior::read);
            }
            return sAllOperationsV7;
        }
    }

    /** Returns a map of operations for the given api level and profiles */
    public static @Nullable UniqueIntMap<CompanionOperation> getOperations(
            int apiLevel, int profiles) {
        synchronized (sLock) {
            if (apiLevel <= 6) {
                if (sMapV6 == null) {
                    sMapV6 = createMapV6();
                }
                return sMapV6;
            }
            return getOperationsV7(profiles);
        }
    }

    /**
     * Creates an operations map overriding pointer input operations with unified implementations.
     *
     * @param baseMap base operations map to copy
     * @return map with alternative pointer input operation readers
     */
    public static @NonNull UniqueIntMap<CompanionOperation> createMapWithNewPointerInputOperations(
            @NonNull UniqueIntMap<CompanionOperation> baseMap) {
        UniqueIntMap<CompanionOperation> customMap = new UniqueIntMap<>();
        customMap.putAll(baseMap);

        // Replace specific opcodes with your alternative Operation readers:
        customMap.remove(Operations.MODIFIER_CLICK);
        customMap.put(Operations.MODIFIER_CLICK, ClickModifierOperation2::read);
        customMap.remove(Operations.TOUCH_EXPRESSION);
        customMap.put(Operations.TOUCH_EXPRESSION, TouchExpressionOperation2::read);
        customMap.remove(Operations.MODIFIER_SCROLL);
        customMap.put(Operations.MODIFIER_SCROLL, ScrollModifierOperation2::read);
        customMap.remove(Operations.MODIFIER_MULTI_CLICK);
        customMap.put(Operations.MODIFIER_MULTI_CLICK, MultiClickModifierOperation2::read);
        customMap.remove(Operations.MODIFIER_RIPPLE);
        customMap.put(Operations.MODIFIER_RIPPLE, RippleModifierOperation2::read);
        customMap.remove(Operations.MODIFIER_TOUCH_DOWN);
        customMap.put(Operations.MODIFIER_TOUCH_DOWN, TouchDownModifierOperation2::read);
        customMap.remove(Operations.MODIFIER_TOUCH_UP);
        customMap.put(Operations.MODIFIER_TOUCH_UP, TouchUpModifierOperation2::read);
        customMap.remove(Operations.MODIFIER_TOUCH_CANCEL);
        customMap.put(Operations.MODIFIER_TOUCH_CANCEL, TouchCancelModifierOperation2::read);
        return customMap;
    }

    /**
     * Returns a map holding exactly the given opcodes, bound to the companion operations the api
     * level knows for them. Opcodes unknown at that api level are skipped. This is how a player
     * with its own set of supported operations, rather than a built-in profile, obtains its
     * companion operations.
     *
     * <p>Unlike {@link #getOperations(int, int)} the result is built on each call and not cached.
     */
    public static @NonNull UniqueIntMap<CompanionOperation> getOperations(
            int apiLevel, @NonNull Set<@NonNull Integer> opcodes) {
        UniqueIntMap<CompanionOperation> map = new UniqueIntMap<>();
        UniqueIntMap<CompanionOperation> allOps = getAllKnownOperations(apiLevel);
        if (allOps == null) {
            return map;
        }
        for (Integer opId : opcodes) {
            if (opId == null) {
                continue;
            }
            CompanionOperation companion = allOps.get(opId);
            if (companion != null) {
                map.put(opId, companion);
            }
        }
        return map;
    }

    /** Returns the cached v7 map for the given profiles, creating it if needed. */
    private static UniqueIntMap<CompanionOperation> getOperationsV7(int profiles) {
        if (sMapV7Cache == null) {
            sMapV7Cache = new HashMap<>();
        }
        UniqueIntMap<CompanionOperation> map = sMapV7Cache.get(profiles);
        if (map == null) {
            map = createMapV7(profiles);
            sMapV7Cache.put(profiles, map);
        }
        return map;
    }

    /**
     * Adds the given opcodes to {@code map}, with the readers registered in {@link
     * #getAllKnownOperations} for api level 7. Opcodes unknown at that level are skipped.
     */
    private static void populateOperations(UniqueIntMap<CompanionOperation> map, int[] opIds) {
        UniqueIntMap<CompanionOperation> allOps = getAllKnownOperations(7);
        if (allOps == null) {
            return;
        }
        for (int opId : opIds) {
            CompanionOperation companion = allOps.get(opId);
            if (companion != null) {
                map.put(opId, companion);
            }
        }
    }

    private static UniqueIntMap<CompanionOperation> createMapV6() {
        UniqueIntMap<CompanionOperation> map = new UniqueIntMap<>();
        populateBaselineV6Operations(map);
        return map;
    }

    /**
     * Operations every v6 player supports: the {@link #populateCommonOperations common
     * operations} plus two that v7 moved behind profiles.
     */
    private static void populateBaselineV6Operations(UniqueIntMap<CompanionOperation> map) {
        populateCommonOperations(map);
        map.put(DATA_SHADER, ShaderData::read);
        map.put(ROOT_CONTENT_BEHAVIOR, RootContentBehavior::read);
    }

    /**
     * Operations every v7 player supports without any profile: the {@link
     * #populateCommonOperations common operations} plus the v7 additions. Profiles add their
     * operations on top of this; see {@link #createMapV7(int)}.
     */
    private static void populateBaselineV7Operations(UniqueIntMap<CompanionOperation> map) {
        populateCommonOperations(map);
        map.put(REM, Rem::read);
        map.put(MATRIX_CONSTANT, MatrixConstant::read);
        map.put(MATRIX_EXPRESSION, MatrixExpression::read);
        map.put(MATRIX_VECTOR_MATH, MatrixVectorMath::read);
    }

    /**
     * Returns the opcodes of one profile family (AndroidX or Widgets): its base operations plus
     * its experimental and / or deprecated operations when those flags are set in {@code
     * profiles}.
     */
    private static int[] profileFamilyOperations(
            int profiles, int[] base, int[] experimental, int[] deprecated) {
        int size = base.length;
        boolean withExperimental = (profiles & PROFILE_EXPERIMENTAL) != 0;
        boolean withDeprecated = (profiles & PROFILE_DEPRECATED) != 0;
        if (withExperimental) {
            size += experimental.length;
        }
        if (withDeprecated) {
            size += deprecated.length;
        }
        int[] result = new int[size];
        int index = 0;
        System.arraycopy(base, 0, result, index, base.length);
        index += base.length;
        if (withExperimental) {
            System.arraycopy(experimental, 0, result, index, experimental.length);
            index += experimental.length;
        }
        if (withDeprecated) {
            System.arraycopy(deprecated, 0, result, index, deprecated.length);
        }
        return result;
    }

    /** Returns the opcodes present in every one of the given sets. */
    private static int[] intersection(ArrayList<int[]> sets) {
        int[] first = sets.get(0);
        int[] result = new int[first.length];
        int count = 0;
        for (int opId : first) {
            boolean inAll = true;
            for (int i = 1; i < sets.size() && inAll; i++) {
                inAll = contains(sets.get(i), opId);
            }
            if (inAll) {
                result[count++] = opId;
            }
        }
        return Arrays.copyOf(result, count);
    }

    private static boolean contains(int[] values, int value) {
        for (int v : values) {
            if (v == value) {
                return true;
            }
        }
        return false;
    }

    /**
     * Creates the v7 operations map for the given profiles: the v7 baseline plus the operations
     * of the requested profiles. When several profile families are requested (e.g. AndroidX and
     * Widgets) only the operations common to all of them are included, so that the document works
     * in every one of those profiles.
     */
    private static UniqueIntMap<CompanionOperation> createMapV7(int profiles) {
        UniqueIntMap<CompanionOperation> mapV7 = new UniqueIntMap<>();
        populateBaselineV7Operations(mapV7);

        ArrayList<int[]> families = new ArrayList<>();
        if ((profiles & PROFILE_ANDROIDX) != 0) {
            families.add(
                    profileFamilyOperations(
                            profiles,
                            PROFILE_ANDROIDX_OPS,
                            PROFILE_ANDROIDX_EXPERIMENTAL_OPS,
                            PROFILE_ANDROIDX_DEPRECATED_OPS));
        }
        if ((profiles & PROFILE_WIDGETS) != 0) {
            families.add(
                    profileFamilyOperations(
                            profiles,
                            PROFILE_WIDGETS_OPS,
                            PROFILE_WIDGETS_EXPERIMENTAL_OPS,
                            PROFILE_WIDGETS_DEPRECATED_OPS));
        }
        // Profiles defined externally (e.g. PROFILE_ANDROID_NATIVE) add no built-in operations.

        if (families.size() == 1) {
            populateOperations(mapV7, families.get(0));
        } else if (families.size() > 1) {
            populateOperations(mapV7, intersection(families));
        }
        return mapV7;
    }

    public static class UniqueIntMap<T> extends IntMap<T> {
        @Override
        public T put(int key, @NonNull T value) {
            assert null == get(key) : "Opcode " + key + " already used in Operations !";
            return super.put(key, value);
        }
    }

    /**
     * Operations present at every supported api level (v6 and v7). Version specific operations
     * are added by {@link #populateBaselineV6Operations} and {@link #populateBaselineV7Operations}.
     */
    private static void populateCommonOperations(UniqueIntMap<CompanionOperation> map) {
        map.put(HEADER, Header::read);
        map.put(DRAW_BITMAP_INT, DrawBitmapInt::read);
        map.put(DATA_BITMAP, BitmapData::read);
        map.put(DATA_BITMAP_FONT, BitmapFontData::read);
        map.put(DATA_TEXT, TextData::read);
        map.put(THEME, Theme::read);
        map.put(CLICK_AREA, ClickArea::read);
        map.put(ROOT_CONTENT_DESCRIPTION, RootContentDescription::read);

        map.put(DRAW_SECTOR, DrawSector::read);
        map.put(DRAW_BITMAP, DrawBitmap::read);
        map.put(DRAW_CIRCLE, DrawCircle::read);
        map.put(DRAW_LINE, DrawLine::read);
        map.put(DRAW_OVAL, DrawOval::read);
        map.put(DRAW_PATH, DrawPath::read);
        map.put(DRAW_RECT, DrawRect::read);
        map.put(DRAW_ROUND_RECT, DrawRoundRect::read);
        map.put(DRAW_TEXT_ON_PATH, DrawTextOnPath::read);
        map.put(DRAW_TEXT_RUN, DrawText::read);
        map.put(DRAW_BITMAP_FONT_TEXT_RUN, DrawBitmapFontText::read);
        map.put(DRAW_TWEEN_PATH, DrawTweenPath::read);
        map.put(DATA_PATH, PathData::read);
        map.put(PAINT_VALUES, PaintData::read);
        map.put(MATRIX_RESTORE, MatrixRestore::read);
        map.put(MATRIX_ROTATE, MatrixRotate::read);
        map.put(MATRIX_SAVE, MatrixSave::read);
        map.put(MATRIX_SCALE, MatrixScale::read);
        map.put(MATRIX_SKEW, MatrixSkew::read);
        map.put(MATRIX_TRANSLATE, MatrixTranslate::read);
        map.put(CLIP_PATH, ClipPath::read);
        map.put(CLIP_RECT, ClipRect::read);
        map.put(DATA_FLOAT, FloatConstant::read);
        map.put(ANIMATED_FLOAT, FloatExpression::read);
        map.put(DRAW_TEXT_ANCHOR, DrawTextAnchored::read);
        map.put(COLOR_EXPRESSIONS, ColorExpression::read);
        map.put(TEXT_FROM_FLOAT, TextFromFloat::read);
        map.put(TEXT_MERGE, TextMerge::read);
        map.put(NAMED_VARIABLE, NamedVariable::read);
        map.put(COLOR_CONSTANT, ColorConstant::read);
        map.put(DATA_INT, IntegerConstant::read);
        map.put(INTEGER_EXPRESSION, IntegerExpression::read);
        map.put(DATA_BOOLEAN, BooleanConstant::read);
        map.put(ID_MAP, DataMapIds::read);
        map.put(ID_LIST, DataListIds::read);
        map.put(FLOAT_LIST, DataListFloat::read);
        map.put(DATA_LONG, LongConstant::read);
        map.put(DRAW_BITMAP_SCALED, DrawBitmapScaled::read);
        map.put(TEXT_LOOKUP, TextLookup::read);
        map.put(TEXT_LOOKUP_INT, TextLookupInt::read);

        map.put(LOOP_START, LoopOperation::read);

        // Layout

        map.put(COMPONENT_START, ComponentStart::read);
        map.put(ANIMATION_SPEC, AnimationSpec::read);

        map.put(MODIFIER_WIDTH, WidthModifierOperation::read);
        map.put(MODIFIER_HEIGHT, HeightModifierOperation::read);
        map.put(MODIFIER_WIDTH_IN, WidthInModifierOperation::read);
        map.put(MODIFIER_HEIGHT_IN, HeightInModifierOperation::read);
        map.put(MODIFIER_COLLAPSIBLE_PRIORITY, CollapsiblePriorityModifierOperation::read);
        map.put(MODIFIER_PADDING, PaddingModifierOperation::read);
        map.put(MODIFIER_BACKGROUND, BackgroundModifierOperation::read);
        map.put(MODIFIER_BORDER, BorderModifierOperation::read);
        map.put(MODIFIER_ROUNDED_CLIP_RECT, RoundedClipRectModifierOperation::read);
        map.put(MODIFIER_CLIP_RECT, ClipRectModifierOperation::read);
        map.put(MODIFIER_CLICK, ClickModifierOperation::read);
        map.put(MODIFIER_TOUCH_DOWN, TouchDownModifierOperation::read);
        map.put(MODIFIER_TOUCH_UP, TouchUpModifierOperation::read);
        map.put(MODIFIER_TOUCH_CANCEL, TouchCancelModifierOperation::read);
        map.put(MODIFIER_VISIBILITY, ComponentVisibilityOperation::read);
        map.put(MODIFIER_OFFSET, OffsetModifierOperation::read);
        map.put(MODIFIER_ZINDEX, ZIndexModifierOperation::read);
        map.put(MODIFIER_GRAPHICS_LAYER, GraphicsLayerModifierOperation::read);
        map.put(MODIFIER_SCROLL, ScrollModifierOperation::read);
        map.put(MODIFIER_MARQUEE, MarqueeModifierOperation::read);
        map.put(MODIFIER_RIPPLE, RippleModifierOperation::read);
        map.put(MODIFIER_DRAW_CONTENT, DrawContentOperation::read);

        map.put(CONTAINER_END, ContainerEnd::read);

        map.put(RUN_ACTION, RunActionOperation::read);
        map.put(HOST_ACTION, HostActionOperation::read);
        map.put(HOST_METADATA_ACTION, HostActionMetadataOperation::read);
        map.put(HOST_NAMED_ACTION, HostNamedActionOperation::read);
        map.put(VALUE_INTEGER_CHANGE_ACTION, ValueIntegerChangeActionOperation::read);
        map.put(
                VALUE_INTEGER_EXPRESSION_CHANGE_ACTION,
                ValueIntegerExpressionChangeActionOperation::read);
        map.put(VALUE_STRING_CHANGE_ACTION, ValueStringChangeActionOperation::read);
        map.put(VALUE_FLOAT_CHANGE_ACTION, ValueFloatChangeActionOperation::read);
        map.put(
                VALUE_FLOAT_EXPRESSION_CHANGE_ACTION,
                ValueFloatExpressionChangeActionOperation::read);

        map.put(LAYOUT_ROOT, RootLayoutComponent::read);
        map.put(LAYOUT_CONTENT, LayoutComponentContent::read);
        map.put(LAYOUT_BOX, BoxLayout::read);
        map.put(LAYOUT_FIT_BOX, FitBoxLayout::read);
        map.put(LAYOUT_COLUMN, ColumnLayout::read);
        map.put(LAYOUT_COLLAPSIBLE_COLUMN, CollapsibleColumnLayout::read);
        map.put(LAYOUT_ROW, RowLayout::read);
        map.put(LAYOUT_COLLAPSIBLE_ROW, CollapsibleRowLayout::read);
        map.put(LAYOUT_CANVAS, CanvasLayout::read);
        map.put(LAYOUT_CANVAS_CONTENT, CanvasContent::read);
        map.put(LAYOUT_TEXT, TextLayout::read);
        map.put(LAYOUT_IMAGE, ImageLayout::read);
        map.put(LAYOUT_STATE, StateLayout::read);
        map.put(DRAW_CONTENT, DrawContent::read);

        map.put(COMPONENT_VALUE, ComponentValue::read);
        map.put(DRAW_ARC, DrawArc::read);
        map.put(DATA_MAP_LOOKUP, DataMapLookup::read);
        map.put(TEXT_MEASURE, TextMeasure::read);
        map.put(TEXT_LENGTH, TextLength::read);
        map.put(TOUCH_EXPRESSION, TouchExpression::read);
        map.put(PATH_TWEEN, PathTween::read);
        map.put(PATH_CREATE, PathCreate::read);
        map.put(PATH_ADD, PathAppend::read);
        map.put(IMPULSE_START, ImpulseOperation::read);
        map.put(IMPULSE_PROCESS, ImpulseProcess::read);
        map.put(PARTICLE_DEFINE, ParticlesCreate::read);
        map.put(PARTICLE_LOOP, ParticlesLoop::read);
        map.put(FUNCTION_CALL, FloatFunctionCall::read);
        map.put(FUNCTION_DEFINE, FloatFunctionDefine::read);
        map.put(CANVAS_OPERATIONS, CanvasOperations::read);

        map.put(ACCESSIBILITY_SEMANTICS, CoreSemantics::read);
        map.put(ATTRIBUTE_IMAGE, ImageAttribute::read);
        map.put(ATTRIBUTE_TEXT, TextAttribute::read);
        map.put(ATTRIBUTE_TIME, TimeAttribute::read);
        map.put(PATH_COMBINE, PathCombine::read);
        map.put(HAPTIC_FEEDBACK, HapticFeedback::read);
        map.put(CONDITIONAL_OPERATIONS, ConditionalOperations::read);
        map.put(DEBUG_MESSAGE, DebugMessage::read);
        map.put(ATTRIBUTE_COLOR, ColorAttribute::read);
    }
}
