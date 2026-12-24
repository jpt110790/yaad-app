import fs from "fs"; import * as acorn from "acorn"; import * as walk from "acorn-walk";
const html=fs.readFileSync("/home/claude/yaad-app/web/index.html","utf8");
const js=html.slice(html.indexOf("<script>")+8, html.lastIndexOf("</script>"));
const ast=acorn.parse(js,{ecmaVersion:"latest"});
const out=new Set(); const dyn=[];
const lit=n=> n.type==="Literal"&&typeof n.value==="string" ? n.value : (n.type==="TemplateLiteral"&&n.expressions.length===0 ? n.quasis[0].value.cooked : null);
const consider=(n)=>{ if(!n) return; const v=lit(n); if(v!=null){ out.add(v); return; } if(n.type==="ConditionalExpression"){ consider(n.consequent); consider(n.alternate); return;} dyn.push(js.slice(n.start,n.end).slice(0,100)); };
walk.full(ast,node=>{
  if(node.type!=="CallExpression"||node.callee.type!=="Identifier") return;
  const f=node.callee.name;
  if(f==="L"&&node.arguments[0]) consider(node.arguments[0]);
  if(f==="tx"&&node.arguments[1]) consider(node.arguments[1]);
  if(f==="Lx"&&node.arguments[0]) consider(node.arguments[0]);
});
// tables passed through L() indirectly
const extra=["Note","Idea","Password","Personal","Reminder","Where I kept it","Document","Notes","Ideas","Passwords","Kept","Docs","Reminders",
 "Aadhaar card","PAN card","Passport","Driving licence","Voter ID","Vehicle RC","Vehicle insurance","PUC certificate","Health insurance","Life insurance","Warranty","Subscription / membership","Bill / renewal","Other document",
 "No reminder","1 day before","1 week before","15 days before","30 days before","60 days before","none","daily","weekly","monthly","yearly",
 "Recently edited","Newest","A–Z","Due date","Good morning","Good afternoon","Good evening",
 "Quick thoughts & lists","Capture it before it’s gone","Encrypted with your PIN","Private, always locked","Date, time & repeat","Item → place, with photo","IDs, insurance, warranties & renewals"];
extra.forEach(x=>out.add(x));
fs.writeFileSync("strings.json",JSON.stringify([...out].sort(),null,1));
console.log("strings:",out.size); console.log("dynamic (not translatable as-is):\n"+dyn.join("\n"));
