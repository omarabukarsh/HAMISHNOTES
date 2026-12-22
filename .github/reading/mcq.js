// أسئلة اختيار من متعدد بعمودين بينهما خط، ومربعات ملاحظات متقطعة وعلامة مائية خفيفة
module.exports=(P)=>{const {P:Q,H,T,L,F,B,C}=P;
const q=(t,o,a,k)=>[{k:'p',t,h:`<b>${t}</b><br>${o.join('<br>')}`,sub:[t,...o]},{k:'p',t:'Answer: '+a,h:`<span style="color:#fbe3cf">Answer: ${a}</span>`},{k:'p',t:'Keep in Mind: '+k,h:`<span style="display:block;border:1px dashed #b5651d;background:#fdf1df;padding:4px"><b>Keep in Mind:</b> ${k}</span><hr>`}];
Q.h_mcq={font:'Carlito',fs:14,b:[C(
 [...q('Q2. The key feature of an analytic study is:',['a) Analysis by time, place, and person.','b) Analysis by host, agent and environment.','c) Calculation of incidence','d) Presence of a comparison group','e) Formulate the hypothesis.'],'d','Without a comparison group, you cannot know if the exposure is different.'),...q('Q3. Choose the correct statement:',['a) It is descriptive','b) It tests a hypothesis'],'b','Analytical studies ask why.')],
 [...q('Q6. The bias arises because the cases were not representative of the general population:',['a) Recall bias','b) Berkesonian bias','c) Selection bias','d) Interviewer bias','e) Attrition'],'c','Selection bias occurs when the study groups do not reflect the source population.'),...q('Q7. Which study is the strongest:',['a) Case series','b) Randomized trial'],'b','Random allocation balances confounders.')])]};
};
