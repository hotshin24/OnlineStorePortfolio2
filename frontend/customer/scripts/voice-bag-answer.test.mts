import { test } from 'node:test';
import { strict as assert } from 'node:assert';
import { voiceBagAnswer } from '../src/lib/voiceAnswer.ts';

const execution = { state: 'NOT_EXECUTED', text: '아직 담거나 주문한 것은 없어요.', missed: ['상품 자료'], records: [] };
const answer = { text: '몇 개 담을까요?', execution, products: [{ styleNo: 'COAT' }] };
const action = (qty: number, needs = ['QTY']) => ({ type: 'ADD_TO_BAG', skuId: 123, qty, needs });

test('수량 안내는 확인 칸의 실제 수량과 같다', () => {
  for (const qty of [1, 2, 5]) {
    assert.equal(voiceBagAnswer(answer, { actions: [action(qty)] }).text, `${qty}개 담을까요?`);
  }
  assert.equal(voiceBagAnswer(answer, { actions: [] }).text, answer.text);
  assert.equal(voiceBagAnswer(answer, { actions: [action(0)] }).text, answer.text);
  assert.equal(voiceBagAnswer(answer, { actions: [action(1), action(2)] }).text, answer.text);
});

test('확인 뒤 성공한 담기만 실행 안내에 반영하고 조회 근거는 보존한다', () => {
  const receipt = '검은 코트, 검정, M 사이즈 1개를 담았어요.';
  const result = voiceBagAnswer(answer, { actions: [action(1)] }, receipt);
  assert.equal(result.execution?.text, receipt);
  assert.deepEqual(result.execution?.missed, execution.missed);
  assert.deepEqual(result.products, answer.products);
  assert.equal(answer.execution.text, execution.text);
  assert.equal(voiceBagAnswer(answer, {}).execution?.text, execution.text);
  assert.equal(voiceBagAnswer(answer, {}, '담은 것을 되돌렸어요.').execution?.text, '담은 것을 되돌렸어요.');
});
