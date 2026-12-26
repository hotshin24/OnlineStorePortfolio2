import { expect, test } from "@playwright/test";
import { CUSTOMER, memberSession, fakeAi, ok } from "./lib";
import { openStudio } from "../lib/ui";

for (const notes of [["Price per item", "On sale"], [], undefined]) {
  test(`스타일리스트 미적용 조건 표시 ${notes === undefined ? "이전 응답" : notes.length ? "안내 있음" : "빈 목록"}`, async ({ page }) => {
    await memberSession(page);
    await fakeAi(page,"members",[ok({text:"조건을 확인했습니다.",...(notes === undefined ? {} : {notApplied:notes}),fake:true})]);
    await page.goto(CUSTOMER);
    await openStudio(page,"Style an outfit");
    const dialog=page.getByRole("dialog",{name:"AI Studio"});
    await dialog.getByRole("radio",{name:"Women",exact:true}).check();
    await dialog.getByRole("button",{name:"Suggest an outfit"}).click();
    const answer=dialog.getByRole("article",{name:"AI answer"});
    await expect(answer).toBeVisible();
    if(notes?.length) {
      await expect(answer.getByRole("note")).toContainText("Price per item, On sale");
      await expect(answer.getByRole("note")).toContainText("Please check these yourself.");
    } else await expect(answer.getByText("We couldn't filter by:",{exact:false})).toHaveCount(0);
  });
}
