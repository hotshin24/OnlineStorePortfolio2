import { test } from 'node:test';
import { strict as assert } from 'node:assert';
import { RepeatBag } from '../src/lib/voiceRepeat.ts';

test('추가 표현은 성공한 상품 한 개로 이어진다', () => {
  const repeat = new RepeatBag();
  repeat.succeeded(123);
  for (const text of ['하나 더', '하나 더 담아 줘', '한 개 더 담아 주세요', '하나 더 추가해 줘', '한 개 더', '한 개 더 추가해 주세요', '추가해', '추가해 줘', '더 담아', '더 담아 줘', '네']) {
    assert.equal(repeat.request(text), 123, text);
  }
});

test('성공 확인 전과 초기화 뒤에는 무엇을 담을지 묻는다', () => {
  const repeat = new RepeatBag();
  assert.equal(repeat.request('하나 더 추가해 줘'), null);
  assert.equal(repeat.request('네'), undefined);
  repeat.succeeded(123);
  repeat.clear();
  assert.equal(repeat.request('더 담아'), null);
});

test('다른 선택이나 수량과 취소 요청을 추가 한 개로 바꾸지 않는다', () => {
  const repeat = new RepeatBag();
  repeat.succeeded(123);
  for (const text of ['두 개 더 담아', '다른 색으로 하나 더', '추가하지 마', '더 담아 주지 마', '검은 코트 보여 줘']) {
    assert.equal(repeat.request(text), undefined, text);
  }
  repeat.succeeded(456);
  assert.equal(repeat.request('하나 더'), 456);
});
