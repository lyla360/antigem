import 'package:amani_files/main.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('fmtSize', () {
    expect(fmtSize(512), '512 B');
    expect(fmtSize(2048), '2.0 KB');
    expect(fmtSize(5 * 1024 * 1024), '5.0 MB');
  });
  test('extOf and categories', () {
    expect(extOf('/a/b.MP4'), 'mp4');
    expect(Category.videos.match('/x/y.mkv'), isTrue);
    expect(Category.images.match('/x/y.mp4'), isFalse);
    expect(Category.apks.match('/x/app.apk'), isTrue);
  });
  test('parseSrt', () {
    final subs = parseSrt(
      '1\n00:00:01,000 --> 00:00:03,500\nمرحبا\n\n'
      '2\n00:00:04,000 --> 00:00:05,000\n<b>بالعالم</b>\n',
    );
    expect(subs.length, 2);
    expect(subs.first.text, 'مرحبا');
    expect(subs.last.text, 'بالعالم');
  });
}
