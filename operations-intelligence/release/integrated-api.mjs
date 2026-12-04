import {createOperationsHandler} from '../panel-handler.mjs';
// The deployment entry imports the existing control center's authed() function.
export function integratedHandler(authed){
 if(typeof authed!=='function')throw Error('Existing administrator session is required');
 return createOperationsHandler({authorize:authed});
}
