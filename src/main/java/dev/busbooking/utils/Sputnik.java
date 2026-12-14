package dev.busbooking.utils;

import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.module.blackbird.BlackbirdModule;

import lombok.Getter;

@SuppressWarnings("deprecation")
// Sit down, let me tell you the story of Sputnik (Спутник) and how this utilities class came to be.
// Back in 2021, out of nowhere, I got handed a little gift, known as Spectaculation, from a newly met online friend.
// Little did I know, that piece of source code changed my life in ways I had not been able to anticipate.
// In late 2021, SkySim (formerly Skyblock Simulator) officially started development, based on superischroma's Spectaculation engine.
// We codenamed it "Sputnik" SkySim (companion of SkySim); Sputnik.java started its life as the junk drawer for that project.
// In early 2022, Spectaculation was showing its age. "Sputnik" had to go, so a new, from-the-ground-up engine (in retrospect: I should've redesigned the architecture, not just rewritten the code) began development,
// aiming to slowly replace Sputnik as it developed. When it was time to choose the new codename, we settled on "Coral".
// Sputnik.java almost got replaced by Coral.java, but my muscle memory did not like that change, so Sputnik stayed, to this day.
// In 2025, the urge to develop something fun for Minecraft rose, again, but Coral, like Sputnik in its era, started to show its cracks.
// So, SkySim "Scarlet" was born, developed from the ground up, with new architectural designs, new systems, and for Minecraft 1.21.11. Endless possibilities, you know.
// SkySim "Scarlet" kept Sputnik.java, and so has almost every single Java project of mine from then on.
// This one is no different.
// Though, to comply with the Ports & Adapters requirement of this course, Venera was born.
// Venera 1 literally rode on a satellite, that is why its called Heavy Sputnik (Тяжёлый Спутник), btw.
// In mid-2022, SkySim "Sputnik" got leaked and has been floating around ever since. Well... There's that.
public class Sputnik {
	@Getter
	private static final ObjectMapper objectMapper = new ObjectMapper();
	static {
		// records only: helpers like SeatSet.isEmpty() must not become an "empty" field
		objectMapper.configure(MapperFeature.AUTO_DETECT_IS_GETTERS, false);
		// a value cached by an older build still reads after a deploy
		objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
		// generated accessors instead of reflection, the redis cache de/sers through this
		// i hope this one is enough i dont want it turn into spaghetti
		objectMapper.registerModule(new BlackbirdModule());
	}
	
	public static String unaccent(String value) {
		if (value == null) {
			return null;
		}
		return Normalizer.normalize(value, Normalizer.Form.NFD)
			.replaceAll("\\p{M}+", "")
			.replace('đ', 'd')
			.replace('Đ', 'D')
		;
	}
	
	public static String containing(String searchText) {
		String escapedText = Sputnik.toLower(Sputnik.unaccent(searchText.trim()));
		escapedText = escapedText.replace("!", "!!");
		escapedText = escapedText.replace("%", "!%");
		escapedText = escapedText.replace("_", "!_");
		return "%" + escapedText + "%";
	}

	public static String toLower(String s) {
		return s.toLowerCase(Locale.ROOT);
	}
	
	// trimmed, null when null or blank
	public static String trimToNull(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}
	
	public static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
	public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
	public static String timeFmtLocal(long epochMs) {
		if (epochMs == 0) {
			return null;
		}
		return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), VIETNAM).format(DATE_TIME);
	}
	
	public static String i64ToString(long value) {
		return String.valueOf(value);
	}
	
	public static boolean optionalPagingSize(int totalSize, Long index, Long size) {
		if (index == null || size == null || index < 0 || size <= 0) {
			return false;
		}
		return index * size < totalSize;
	}
	
	// 0-based, so 0 is the first page. null when null or blank
	public static Long parsePageIndex(String value) {
		return parsePaging(value, 0, Long.MAX_VALUE); // fuck it
	}
	
	// null when null or blank, 1 to 1000
	public static Long parsePageSize(String value) {
		return parsePaging(value, 1, 1000);
	}
	
	private static Long parsePaging(String value, long minimum, long maximum) {
		String trimmed = Sputnik.trimToNull(value);
		if (trimmed == null) {
			return null;
		}
		long parsed = Long.parseLong(trimmed);
		if (parsed < minimum || parsed > maximum) {
			throw new IllegalArgumentException("paging value must be between " + minimum + " and " + maximum);
		}
		return parsed;
	}
	
	// specialized, null is -1
	public static long uqhashQuadBoxedLong(Long a, Long b, Long c, Long d) {
		return uqhash_quad(
			a == null ? -1L : a,
			b == null ? -1L : b, 
			c == null ? -1L : c,
			d == null ? -1L : d
		);
	}
	
	// !!! From skysim/qphash.h (SkySim std C library) !!!
	public static long uqhash_quad(long a, long b, long c, long d) {
		long h = 0x9E3779B97F4A7C15L;
		h = uqh_sm_mix(h ^ a); h = uqh_sm_mix(h ^ b);
		h = uqh_sm_mix(h ^ c); h = uqh_sm_mix(h ^ d);
		return h;
	}
	
	// splitmix64
	public static long uqh_sm_mix(long z) {
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}
} 
