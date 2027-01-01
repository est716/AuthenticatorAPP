import 'package:material_ui/material_ui.dart';

ThemeData appTheme(Brightness brightness) {
  final dark = brightness == Brightness.dark;
  final primary = dark ? const Color(0xFF34D399) : const Color(0xFF059669);
  final colors = ColorScheme.fromSeed(
    seedColor: primary,
    brightness: brightness,
  ).copyWith(
    primary: primary,
    onPrimary: const Color(0xFF061C14),
    surface: dark ? const Color(0xFF1B211E) : Colors.white,
    onSurface: dark ? const Color(0xFFE1E3E0) : const Color(0xFF191C1B),
    onSurfaceVariant: dark ? const Color(0xFFBFC9C3) : const Color(0xFF5F6361),
    error: dark ? const Color(0xFFFF6B6B) : const Color(0xFFDC2626),
  );
  return ThemeData(
    useMaterial3: true,
    colorScheme: colors,
    scaffoldBackgroundColor: dark
        ? const Color(0xFF101412)
        : const Color(0xFFF6F8F7),
  );
}
