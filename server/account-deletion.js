const form = document.querySelector("form");
const email = document.querySelector("#email");
const code = document.querySelector("#code");
const verify = document.querySelector("#verify");
const button = document.querySelector("#submit");
const statusText = document.querySelector("#status");

async function post(path, body, token) {
  const headers = {"Content-Type": "application/json"};
  if (token) headers.Authorization = "Bearer " + token;
  const response = await fetch(path, {method: "POST", headers, body: JSON.stringify(body)});
  const result = await response.json();
  if (!response.ok) throw new Error(typeof result.detail === "string" ? result.detail : "Request failed. Try again.");
  return result;
}

form.addEventListener("submit", async event => {
  event.preventDefault();
  button.disabled = true;
  try {
    if (verify.hidden) {
      await post("account/code", {email: email.value});
      email.readOnly = true;
      verify.hidden = false;
      code.required = true;
      code.focus();
      button.textContent = "Delete my account";
      statusText.textContent = "Check your email. The code expires in 10 minutes.";
    } else {
      const session = await post("account/verify", {email: email.value, code: code.value});
      await post("account/delete", {}, session.token);
      form.hidden = true;
      statusText.textContent = "Your account has been deleted. Associated assistant data, if any, is queued for removal.";
    }
  } catch (error) {
    statusText.textContent = error.message;
  } finally {
    button.disabled = false;
  }
});
