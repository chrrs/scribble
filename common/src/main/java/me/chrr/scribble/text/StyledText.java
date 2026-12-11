package me.chrr.scribble.text;

import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.*;
import net.minecraft.network.chat.contents.PlainTextContents;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A string of text that can have formatting applied to various parts
 * of its contents. Internally, it's divided into smaller segments with
 * their own formatting each. This rich text can be converted into Minecraft's
 * built-in text component system, or into color-coded plain strings.
 * <br>
 * Note that a RichText instance is immutable, and every method will create a
 * new instance. Treat this class as a sort of `String` alternative.
 * <br>
 * We could've used {@link net.minecraft.network.chat.MutableComponent} for this,
 * but we need something more flexible to easily edit portions, and make sure the
 * amount of segments doesn't spiral out of control.
 *
 * @author chrrrs
 */
@NullMarked
public class StyledText implements FormattedText {
    public static final StyledText EMPTY = new StyledText(List.of());

    private final List<Segment> segments;

    /**
     * Create a new RichText object from existing segments.
     *
     * @param segments segments to inherit.
     */
    public StyledText(List<Segment> segments) {
        this.segments = segments;
    }

    /**
     * Create a new single-segment RichText object from existing text and style.
     *
     * @param text  text of the segment.
     * @param style text style of the segment.
     */
    public StyledText(String text, Style style) {
        this(List.of(new Segment(text, style)));
    }

    /**
     * Create a new RichText instance from a color-coded string. Colors
     * should be indicated with the paragraph-symbol (§) according to the
     * <a href="https://minecraft.wiki/w/Formatting_codes">formatting codes</a>
     * available.
     *
     * @param input the color-coded input string.
     * @return a RichText instance containing exactly the same text as the input.
     */
    public static StyledText fromFormattedString(String input) {
        List<Segment> segments = new ArrayList<>();

        StringBuilder text = new StringBuilder();
        ChatFormatting color = ChatFormatting.RESET;
        Set<ChatFormatting> modifiers = new HashSet<>();

        for (int i = 0; i < input.length(); ) {
            int codePoint = input.codePointAt(i);
            i += Character.charCount(codePoint);

            if (codePoint == (int) '§') {
                if (i >= input.length()) {
                    break;
                }

                char code = input.charAt(i);
                i++;

                ChatFormatting formatting = ChatFormatting.getByCode(code);
                if (formatting != null) {
                    if (!text.isEmpty()) {
                        segments.add(new Segment(text.toString(), ChatFormattingUtil.toStyle(color, modifiers)));
                        text = new StringBuilder();
                    }

                    if (ChatFormattingUtil.isFormat(formatting)) {
                        modifiers.add(formatting);
                    } else if (formatting == ChatFormatting.BLACK) {
                        color = ChatFormatting.RESET;
                        modifiers.clear();
                    } else {
                        color = formatting;
                        modifiers.clear();
                    }
                }
            } else {
                text.appendCodePoint(codePoint);
            }
        }

        if (!text.isEmpty()) {
            segments.add(new Segment(text.toString(), ChatFormattingUtil.toStyle(color, modifiers)));
        }

        return new StyledText(segments);
    }

    /**
     * Create a new styled text instance from a vanilla formatted text component.
     *
     * @param formattedText The text component to convert.
     * @return An equivalent styled text instance.
     */
    public static StyledText fromFormattedText(FormattedText formattedText) {
        List<Segment> segments = new ArrayList<>();

        formattedText.visitUnbounded((style, text) -> {
            segments.add(new Segment(text, style));
            return Optional.empty();
        }, Style.EMPTY);

        return new StyledText(segments).mergeSimilarSegments();
    }

    /**
     * Merges consecutive segments with the same color and modifiers attributes into a single segment.
     *
     * @return a new {@link StyledText} object that has the same contents in potentially fewer segments.
     */
    private StyledText mergeSimilarSegments() {
        if (this.segments.isEmpty()) {
            return this;
        }

        List<Segment> mergedSegments = new ArrayList<>();
        Segment previousSegment = null;

        for (Segment segment : this.segments) {
            if (previousSegment == null) {
                previousSegment = segment;
                continue;
            }

            if (previousSegment.style == segment.style) {
                previousSegment = new Segment(
                        previousSegment.text + segment.text,
                        previousSegment.style
                );
            } else {
                mergedSegments.add(previousSegment);
                previousSegment = segment;
            }
        }

        mergedSegments.add(previousSegment);

        return new StyledText(mergedSegments);
    }

    /**
     * @return the text without any formatting.
     */
    public String getPlainText() {
        return segments.stream()
                .map(segment -> segment.text)
                .collect(Collectors.joining());
    }

    /**
     * @return if the rich text has a length of zero.
     */
    public boolean isEmpty() {
        return getPlainText().isEmpty();
    }

    /**
     * @return the length of the plain text.
     */
    public int getLength() {
        return segments.stream()
                .map(segment -> segment.text.length())
                .reduce(0, Integer::sum);
    }

    /**
     * Get a smaller portion of the rich text.
     *
     * @param start start of the sub-text (inclusive).
     * @param end   end of the sub-text (exclusive).
     * @return the selected sub-text.
     */
    public StyledText subText(int start, int end) {
        int current = 0;
        List<Segment> subSegments = new ArrayList<>();
        for (Segment segment : segments) {
            int length = segment.text.length();

            // We're before the segment we're searching for
            if (current + length <= start) {
                current += length;
                continue;
            }

            // We're after the segment, so we can stop
            if (current >= end) {
                break;
            }

            int localStart = Math.max(0, start - current);
            int localEnd = Math.min(length, end - current);

            subSegments.add(new Segment(segment.text.substring(localStart, localEnd), segment.style));
            current += length;
        }

        return new StyledText(subSegments);
    }

    /**
     * Returns the rich text with a portion replaced.
     *
     * @param start       start of the replacement area (inclusive).
     * @param end         end of the replacement area (exclusive).
     * @param replacement text to replace the area with.
     * @return a RichText instance with the text in the specified area replaced.
     */
    public StyledText replace(int start, int end, StyledText replacement) {
        int current = 0;
        List<Segment> newSegments = new ArrayList<>();
        boolean replacementAppended = false;
        for (Segment segment : this.segments) {
            int length = segment.text.length();

            // We're before the segment we're replacing in
            if (current + length <= start) {
                newSegments.add(segment);
                current += length;
                continue;
            }

            // We're after the segment we're replacing in
            if (current >= end) {
                newSegments.add(segment);
                continue;
            }

            int localStart = Math.max(0, start - current);
            int localEnd = Math.min(length, end - current);

            // There's some text before our region
            if (localStart > 0) {
                newSegments.add(new Segment(segment.text.substring(0, localStart), segment.style));
            }

            if (!replacement.isEmpty() && !replacementAppended) {
                newSegments.addAll(replacement.segments);
                replacementAppended = true;
            }

            // There's some text after our region
            if (localEnd < length) {
                newSegments.add(new Segment(segment.text.substring(localEnd), segment.style));
            }

            current += length;
        }

        return new StyledText(newSegments).mergeSimilarSegments();
    }

    /**
     * Inserts a piece of text into the {@link StyledText} at the specified text offset.
     *
     * <p>If the offset is beyond the end of the current text, the new segments are appended at the end.
     * The method splits existing segments if necessary and merges similar styled segments afterwards.</p>
     *
     * @param offset the position at which to insert the new segments (including formatting characters)
     * @param text   the rich text to insert
     * @return a new {@link StyledText} instance with the segments inserted
     */
    public StyledText insert(int offset, StyledText text) {
        if (text.isEmpty()) {
            return this;
        }

        if (this.segments.isEmpty()) {
            return text;
        }

        List<Segment> combinedSegments = new ArrayList<>(segments);

        int currentOffset = 0;
        for (int i = 0; i < segments.size(); i++) {
            Segment segment = segments.get(i);
            int segmentLength = segment.text.length();

            // Check if we should insert into/before this segment
            if (offset > currentOffset + segmentLength) {
                // We're before the segment we're searching for
                currentOffset += segmentLength;
                continue;
            }

            // former localOffset
            int inSegmentOffset = offset - currentOffset;

            // Merging segments in a specific order, to keep the indices correct.
            // First: adding new segments
            combinedSegments.remove(i);
            combinedSegments.addAll(i, text.segments);

            boolean shouldSplitSegment = offset < currentOffset + segmentLength;
            if (shouldSplitSegment) {
                // Second: add the end part of the split segment
                Segment segmentEndPart = new Segment(segment.text.substring(inSegmentOffset), segment.style);
                combinedSegments.add(i + text.segments.size(), segmentEndPart);
            }

            // Third: add the start part of the split segment
            if (offset - currentOffset > 0) {
                Segment segmentStartPart =
                        new Segment(segment.text.substring(0, inSegmentOffset), segment.style);
                combinedSegments.add(i, segmentStartPart);
            }

            break;
        }

        return new StyledText(combinedSegments).mergeSimilarSegments();
    }

    /**
     * Apply formatting to a subsection of the rich text. This subsection can
     * have differing colors and formatting.
     *
     * @param start    the start of the subsection (inclusive).
     * @param end      the end of the subsection (exclusive).
     * @param modifier the modification to apply to all styles in between.
     * @return a RichText instance with the specified formatting applied.
     */
    public StyledText apply(int start, int end, Function<Style, Style> modifier) {
        if (start == end) {
            return this;
        }

        int current = 0;
        List<Segment> newSegments = new ArrayList<>();
        for (Segment segment : segments) {
            int length = segment.text.length();

            // We're before the segment we're modifying in
            if (current + length <= start) {
                newSegments.add(segment);
                current += length;
                continue;
            }

            // We're after the segment we're modifying in
            if (current >= end) {
                newSegments.add(segment);
                continue;
            }

            int localStart = Math.max(0, start - current);
            int localEnd = Math.min(length, end - current);

            // There's some text before our region
            if (localStart > 0)
                newSegments.add(new Segment(segment.text.substring(0, localStart), segment.style));

            // The text we're modifying
            String modifiedText = segment.text.substring(localStart, localEnd);
            newSegments.add(new Segment(modifiedText, modifier.apply(segment.style)));

            // There's some text after our region
            if (localEnd < length)
                newSegments.add(new Segment(segment.text.substring(localEnd), segment.style));

            current += length;
        }

        return new StyledText(newSegments);
    }

    /**
     * Get the rich text as a color-coded string, in line with what is described
     * on the <a href="https://minecraft.wiki/w/Formatting_codes">Formatting Codes wiki page</a>.
     * Note that this'll lossily replace some colors with the formatting codes
     * most closely representing the target color. It doesn't support any
     * custom fonts, hover/click events, etc.
     *
     * @return the color-coded string.
     */
    public String getAsFormattedStringLossy() {
        StringBuilder out = new StringBuilder();

        TextColor currentColor = null;
        EnumSet<StyleFlag> currentFlags = EnumSet.noneOf(StyleFlag.class);

        for (Segment segment : segments) {
            if (segment.text.isEmpty())
                continue;

            boolean colorChanged = !Objects.equals(currentColor, segment.style.getColor());
            EnumSet<StyleFlag> segmentFlags = StyleFlag.fromStyle(segment.style);

            EnumSet<StyleFlag> toAdd = EnumSet.copyOf(segmentFlags);
            EnumSet<StyleFlag> toRemove = EnumSet.copyOf(currentFlags);
            toRemove.removeAll(segmentFlags);

            if (colorChanged || !toRemove.isEmpty()) {
                TextColor color = segment.style.getColor();
                if (color == null) out.append(ChatFormatting.BLACK);
                else out.append(legacyFormattingFromTextColor(color));
            } else {
                toAdd.removeAll(currentFlags);
            }

            for (StyleFlag flag : toAdd)
                out.append(flag.getLegacyFormat());

            out.append(segment.text);

            currentColor = segment.style.getColor();
            currentFlags = segmentFlags;
        }

        return out.toString();
    }

    /**
     * Find the closest formatting code that represents the given color.
     *
     * @param color the TextColor to convert. This can be any RGB color.
     * @return the formatting code best representing the given text color.
     */
    private static ChatFormatting legacyFormattingFromTextColor(TextColor color) {
        // If the color has a name, we can look it up directly.
        ChatFormatting byName = ChatFormattingUtil.getByName(color.serialize());
        if (byName != null)
            return byName;

        // Otherwise, let's find the closest matching color.
        ChatFormatting closest = ChatFormatting.BLACK;
        int distance = Integer.MAX_VALUE;
        for (ChatFormatting formatting : ChatFormatting.values()) {
            TextColor textColor = TextColor.fromLegacyFormat(formatting);
            if (textColor == null)
                continue;

            // Find the Euclidean distance between the two colors (without taking the square root).
            int colorValue = color.getValue();
            int dr = Math.abs((colorValue >> 16 & 0xff) - (color.getValue() >> 16 & 0xff));
            int dg = Math.abs((colorValue >> 8 & 0xff) - (color.getValue() >> 8 & 0xff));
            int db = Math.abs((colorValue & 0xff) - (color.getValue() & 0xff));

            int dist = dr + dg + db;
            if (dist < distance) {
                closest = formatting;
                distance = dist;
            }
        }

        return closest;
    }

    /**
     * Get the rich text as a vanilla {@link MutableComponent}. Note that this text content is valid for
     * this client only!
     *
     * @return this rich-text as mutable text.
     */
    public MutableComponent getAsMutableComponent() {
        StyledText text = this;
        return MutableComponent.create(new ComponentContents() {
            @Override
            public <T> Optional<T> visitUnbounded(FormattedText.StyledContentConsumer<T> consumer, Style style) {
                return text.visitUnbounded(consumer, style);
            }

            @Override
            public <T> Optional<T> visitUnbounded(FormattedText.ContentConsumer<T> consumer) {
                return text.visitUnbounded(consumer);
            }

            // This is not accurate, but these contents are never sent to the
            // server, so it doesn't need to be.
            @Override
            public MapCodec<? extends ComponentContents> codec() {
                return PlainTextContents.MAP_CODEC;
            }
        });
    }

    /**
     * Get the common color and modifiers (style) in the specified text range.
     * The color returned will be null if the range has multiple colors.
     *
     * @param start start of text range (inclusive).
     * @param end   end of text range (exclusive).
     * @return a pair with the common color and modifiers.
     */
    public Style getCommonStyle(int start, int end) {
        Style style = null;

        int current = 0;
        for (Segment segment : segments) {
            int length = segment.text.length();

            // If we have a zero-width selection, we want the formatting of
            // the segment before it.
            if (start == end && start <= current + length)
                return segment.style;

            // We're before the segment we're searching for
            if (current + length <= start) {
                current += length;
                continue;
            }

            // We're after the segment, so we can stop
            if (current >= end)
                break;

            // For the first segment, we initialize the values. Otherwise,
            // we just adapt them to the current segment.
            if (style == null) {
                style = segment.style;
            } else {
                style = StyleFlag.retainFlags(style, StyleFlag.fromStyle(segment.style));

                if (style.getColor() != segment.style.getColor())
                    style = style.withColor((TextColor) null);
            }

            current += length;
        }

        return Optional.ofNullable(style).orElse(Style.EMPTY);
    }

    @Override
    public <T> Optional<T> visitUnbounded(ContentConsumer<T> consumer) {
        for (Segment segment : segments) {
            Optional<T> out = consumer.accept(segment.text);
            if (out.isPresent()) {
                return out;
            }
        }

        return Optional.empty();
    }

    @Override
    public <T> Optional<T> visitUnbounded(StyledContentConsumer<T> consumer, Style baseStyle) {
        for (Segment segment : segments) {
            Optional<T> out = consumer.accept(segment.style, segment.text);
            if (out.isPresent()) {
                return out;
            }
        }

        return Optional.empty();
    }

    @Override
    public String getString(int limit) {
        String text = this.getPlainText();
        return limit >= text.length() ? text : text.substring(0, limit);
    }

    @Override
    public String toString() {
        return "RichText{" +
                "segments=" + segments +
                '}';
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        StyledText styledText = (StyledText) o;
        return Objects.equals(segments, styledText.segments);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(segments);
    }

    /**
     * A segment of rich text. This segment can only have a single color and set of
     * modifiers.
     *
     * @param text  the text that the segment represents.
     * @param style the text style of the segment.
     */
    public record Segment(String text, Style style) {
    }
}
